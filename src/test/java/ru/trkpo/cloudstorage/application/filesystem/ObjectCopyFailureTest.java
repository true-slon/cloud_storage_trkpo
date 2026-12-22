package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectCopyFailureTest extends ObjectCopyTestSupport {

    @Test
    void rejectsInsufficientQuotaBeforeWritingBlobsOrCopies() {
        UUID sourceId = UUID.randomUUID();
        FileEntity source = file(sourceId, "large.bin", "files/large", 500, false);
        when(fileRepository.findByIdAndOwner_Id(sourceId, userId)).thenReturn(Optional.of(source));
        doThrow(new StorageQuotaExceededException()).when(quotaService).addUsedBytes(userId, 500);

        ObjectCopyException exception = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(command(new ObjectReference(MoveObjectType.FILE, sourceId)))
        );

        assertEquals(ObjectCopyError.STORAGE_QUOTA_EXCEEDED, exception.getError());
        assertEquals(0, storage.storeCalls);
        verify(fileRepository, never()).saveAndFlush(any());
        verify(linkRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsInsufficientQuotaBeforeWritingWhenCopyingToRoot() {
        UUID sourceId = UUID.randomUUID();
        FileEntity source = file(sourceId, "large.bin", "files/large", 500, false);
        when(fileRepository.findByIdAndOwner_Id(sourceId, userId)).thenReturn(Optional.of(source));
        doThrow(new StorageQuotaExceededException()).when(quotaService).addUsedBytes(userId, 500);

        ObjectCopyException exception = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(new CopyObjectsCommand(
                        userId,
                        java.util.List.of(new ObjectReference(MoveObjectType.FILE, sourceId)),
                        null,
                        "127.0.0.1"
                ))
        );

        assertEquals(ObjectCopyError.STORAGE_QUOTA_EXCEEDED, exception.getError());
        assertEquals(0, storage.storeCalls);
        verify(fileRepository, never()).saveAndFlush(any());
        verify(linkRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsForeignSourceWhenCopyingToRoot() {
        UUID sourceId = UUID.randomUUID();
        when(fileRepository.findByIdAndOwner_Id(sourceId, userId)).thenReturn(Optional.empty());
        when(fileRepository.existsById(sourceId)).thenReturn(true);

        ObjectCopyException exception = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(new CopyObjectsCommand(
                        userId,
                        java.util.List.of(new ObjectReference(MoveObjectType.FILE, sourceId)),
                        null,
                        "127.0.0.1"
                ))
        );

        assertEquals(ObjectCopyError.ACCESS_DENIED, exception.getError());
        verify(quotaService, never()).addUsedBytes(eq(userId), anyLong());
        assertEquals(0, storage.storeCalls);
    }

    @Test
    void rejectsForeignDestinationFolder() {
        UUID foreignFolderId = UUID.randomUUID();
        when(folderRepository.findByIdAndOwner_Id(foreignFolderId, userId)).thenReturn(Optional.empty());
        when(folderRepository.existsById(foreignFolderId)).thenReturn(true);

        ObjectCopyException exception = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(new CopyObjectsCommand(
                        userId,
                        java.util.List.of(new ObjectReference(MoveObjectType.FILE, UUID.randomUUID())),
                        foreignFolderId,
                        "127.0.0.1"
                ))
        );

        assertEquals(ObjectCopyError.ACCESS_DENIED, exception.getError());
        verify(quotaService, never()).addUsedBytes(eq(userId), anyLong());
        assertEquals(0, storage.storeCalls);
    }

    @Test
    void snapshotFailurePreventsEveryCopyAndQuotaReservation() {
        UUID validId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        FileEntity source = file(validId, "valid.txt", "files/valid", 10, false);
        when(fileRepository.findByIdAndOwner_Id(validId, userId)).thenReturn(Optional.of(source));
        when(fileRepository.findByIdAndOwner_Id(missingId, userId)).thenReturn(Optional.empty());
        when(fileRepository.existsById(missingId)).thenReturn(false);

        ObjectCopyException exception = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(command(
                        new ObjectReference(MoveObjectType.FILE, validId),
                        new ObjectReference(MoveObjectType.FILE, missingId)
                ))
        );

        assertEquals(ObjectCopyError.OBJECT_NOT_FOUND, exception.getError());
        assertEquals(0, storage.storeCalls);
        verify(quotaService, never()).addUsedBytes(eq(userId), anyLong());
        verify(fileRepository, never()).saveAndFlush(any());
    }

    @Test
    void rollsBackAndDeletesEarlierAndPartiallyStoredBlobsOnMidCopyFailure() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        FileEntity first = file(firstId, "first.txt", "files/first", 5, false);
        FileEntity second = file(secondId, "second.txt", "files/second", 7, false);
        storage.seed(first.getStorageObjectKey(), "first");
        storage.seed(second.getStorageObjectKey(), "second");
        storage.failOnStoreCall = 2;
        when(fileRepository.findByIdAndOwner_Id(firstId, userId)).thenReturn(Optional.of(first));
        when(fileRepository.findByIdAndOwner_Id(secondId, userId)).thenReturn(Optional.of(second));
        RecordingTransactionManager transactionManager = new RecordingTransactionManager();

        ObjectCopyException exception = assertThrows(ObjectCopyException.class, () ->
                inTransaction(transactionManager).copy(command(
                        new ObjectReference(MoveObjectType.FILE, firstId),
                        new ObjectReference(MoveObjectType.FILE, secondId)
                ))
        );

        assertEquals(ObjectCopyError.STORAGE_UNAVAILABLE, exception.getError());
        assertInstanceOf(StoragePortException.class, exception.getCause());
        assertEquals(1, transactionManager.rolledBack);
        assertEquals(0, transactionManager.committed);
        assertEquals(java.util.List.of(
                "files/" + UUID.nameUUIDFromBytes("copy-1".getBytes(StandardCharsets.UTF_8)),
                "files/" + UUID.nameUUIDFromBytes("copy-2".getBytes(StandardCharsets.UTF_8))
        ), storage.deletedKeys);
        assertEquals(2, storage.storeCalls);
        verify(quotaService).addUsedBytes(userId, 12);
        verify(fileRepository).saveAndFlush(any(FileEntity.class));
    }
}
