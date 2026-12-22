package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.port.CachePort;

import java.time.Duration;
import java.util.function.Function;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
class StorageCache {

    private static final Duration TTL = Duration.ofMinutes(5);

    private final CachePort cachePort;

    <T> T getOrLoad(String key, Supplier<T> load, Function<String, T> decode, Function<T, String> encode) {
        var cached = cachePort.get(key);
        if (cached.isPresent()) {
            return decode.apply(cached.get());
        }
        T result = load.get();
        cachePort.put(key, encode.apply(result), TTL);
        return result;
    }

    void evictAfterCommit(String key) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cachePort.evict(key);
                }
            });
        } else {
            cachePort.evict(key);
        }
    }
}
