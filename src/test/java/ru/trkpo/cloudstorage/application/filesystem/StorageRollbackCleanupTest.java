package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.trash.StorageCleanupQueue;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class StorageRollbackCleanupTest {

    @Test
    void unknownCommitOutcomeNeverDestroysPotentiallyCommittedContent() {
        var storage = mock(StoragePort.class);
        var queue = mock(StorageCleanupQueue.class);
        var cleanup = new StorageRollbackCleanup(storage, queue);
        TransactionSynchronizationManager.initSynchronization();
        try {
            cleanup.trackNewObject("files/new");
            TransactionSynchronizationManager.getSynchronizations().getFirst()
                    .afterCompletion(TransactionSynchronization.STATUS_UNKNOWN);
            verifyNoInteractions(storage, queue);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
