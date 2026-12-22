package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.trash.StorageCleanupQueue;

@Slf4j
@Component
@RequiredArgsConstructor
public class StorageRollbackCleanup {

    private final StoragePort storage;
    private final StorageCleanupQueue queue;

    // Register before writing because the storage request can fail after saving the object.
    public void trackNewObject(String key) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    deleteOrQueue(key);
                } else if (status == STATUS_UNKNOWN) {
                    log.error("Unknown transaction outcome, check storage key {} before deletion", key);
                }
            }
        });
    }

    private void deleteOrQueue(String key) {
        try {
            storage.delete(key);
        } catch (StoragePortException failure) {
            log.warn("Failed to remove {} on rollback, scheduling cleanup", key, failure);
            queue.enqueueAfterRollback(key);
        }
    }
}
