package ru.trkpo.cloudstorage.application.cache;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.port.CachePort;

@Component
public class CacheInvalidator {

    private final CachePort cachePort;

    public CacheInvalidator(CachePort cachePort) {
        this.cachePort = cachePort;
    }

    public void evictAfterCommit(String key) {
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
