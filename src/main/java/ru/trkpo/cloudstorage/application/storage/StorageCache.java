package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.CachePortException;

import java.time.Duration;
import java.util.function.Function;
import java.util.function.Supplier;

@Slf4j
@Component
@RequiredArgsConstructor
class StorageCache {

    private static final Duration TTL = Duration.ofMinutes(5);

    private final CachePort cachePort;

    <T> T getOrLoad(String key, Supplier<T> load, Function<String, T> decode, Function<T, String> encode) {
        CachePort.Fill fill;
        try {
            var cached = cachePort.get(key);
            if (cached.isPresent()) {
                return decode.apply(cached.get());
            }
            // Reserve before reading so a concurrent commit can cancel this fill.
            fill = cachePort.beginFill(key, TTL);
        } catch (CachePortException failure) {
            log.debug("Reading directly from the database for {}", key, failure);
            return load.get();
        }

        T result = load.get();
        if (fill == CachePort.Fill.SKIP) {
            return result;
        }
        try {
            fill.publish(encode.apply(result));
        } catch (CachePortException failure) {
            // The database read already succeeded. Never repeat it on a failed publish.
            log.debug("Could not cache {}", key, failure);
        }
        return result;
    }

    void evictAfterCommit(String key) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict(key);
                }
            });
        } else {
            evict(key);
        }
    }

    private void evict(String key) {
        try {
            cachePort.evict(key);
        } catch (CachePortException failure) {
            // The database change is committed and the adapter has retired the old keys.
            log.debug("Could not evict {}", key, failure);
        }
    }
}
