package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.preview.FileUploadedEvent;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectCopyServiceTest extends ObjectCopyTestSupport {

    @Test
    void copiesFileToIndependentBlobWithNewMetadataAndCollisionSafeName() {
        UUID sourceId = UUID.randomUUID();
        FileEntity source = file(sourceId, "report.pdf", "files/" + sourceId, 17, false);
        storage.seed(source.getStorageObjectKey(), "original-content");
        when(fileRepository.findByIdAndOwner_Id(sourceId, userId)).thenReturn(Optional.of(source));
        when(fileRepository.existsInFolderWithName(userId, destinationId, "report.pdf")).thenReturn(true);

        CopyObjectsResponse response = transactionalService().copy(command(
                new ObjectReference(MoveObjectType.FILE, sourceId)
        ));

        assertEquals(1, response.results().size());
        CopyItemResult result = response.results().getFirst();
        assertEquals(sourceId, result.sourceId());
        assertNotEquals(sourceId, result.id());
        assertEquals(MoveObjectType.FILE, result.type());
        verify(quotaService).addUsedBytes(userId, 17);
        verify(eventPublisher).publishEvent(new FileUploadedEvent(result.id()));

        var savedFile = org.mockito.ArgumentCaptor.forClass(FileEntity.class);
        verify(fileRepository).saveAndFlush(savedFile.capture());
        FileEntity copy = savedFile.getValue();
        assertEquals(result.id(), copy.getId());
        assertEquals("report (1).pdf", copy.getName());
        assertEquals(source.getMimeType(), copy.getMimeType());
        assertEquals(source.getSizeBytes(), copy.getSizeBytes());
        assertEquals(source.getChecksumSha256(), copy.getChecksumSha256());
        assertNotEquals(source.getStorageObjectKey(), copy.getStorageObjectKey());
        assertNotEquals(source.getCreatedAt(), copy.getCreatedAt());
        assertTrue(storage.exists(copy.getStorageObjectKey()));
        assertEquals("original-content", storage.content(copy.getStorageObjectKey()));

        storage.delete(source.getStorageObjectKey());
        assertTrue(storage.exists(copy.getStorageObjectKey()));
        var savedLink = org.mockito.ArgumentCaptor.forClass(FileFolderLinkEntity.class);
        verify(linkRepository).saveAndFlush(savedLink.capture());
        assertEquals(result.id(), savedLink.getValue().getFile().getId());
        assertEquals(destinationId, savedLink.getValue().getFolder().getId());
    }

    @Test
    void copiesFileToRootWithoutCreatingAFolderLink() {
        UUID sourceId = UUID.randomUUID();
        FileEntity source = file(sourceId, "report.pdf", "files/" + sourceId, 17, false);
        storage.seed(source.getStorageObjectKey(), "original-content");
        when(fileRepository.findByIdAndOwner_Id(sourceId, userId)).thenReturn(Optional.of(source));
        when(fileRepository.existsAtRootWithName(userId, "report.pdf")).thenReturn(true);

        CopyObjectsResponse response = transactionalService().copy(new CopyObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FILE, sourceId)),
                null,
                "127.0.0.1"
        ));

        CopyItemResult result = response.results().getFirst();
        assertEquals(sourceId, result.sourceId());
        assertNotEquals(sourceId, result.id());
        verify(quotaService).addUsedBytes(userId, 17);
        verify(fileRepository).existsAtRootWithName(userId, "report.pdf");

        var savedFile = org.mockito.ArgumentCaptor.forClass(FileEntity.class);
        verify(fileRepository).saveAndFlush(savedFile.capture());
        assertEquals("report (1).pdf", savedFile.getValue().getName());
        assertTrue(storage.exists(savedFile.getValue().getStorageObjectKey()));
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
        verify(folderRepository, never()).findByIdAndOwner_Id(isNull(), eq(userId));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, null));
    }

    @Test
    void copiesFolderTreeToRootWithRootPathsAndQuota() {
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FolderEntity child = folder(UUID.randomUUID(), source, "child", "/source/child");
        FileEntity sourceFile = file(UUID.randomUUID(), "report.txt", "files/report", 23, false);
        storage.seed(sourceFile.getStorageObjectKey(), "root-copy-content");
        when(folderRepository.findByIdAndOwner_Id(source.getId(), userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByOwner_IdAndFullPathStartingWith(userId, "/source/"))
                .thenReturn(List.of(child));
        when(folderRepository.existsSiblingNamed(userId, null, "source")).thenReturn(true);
        when(fileRepository.findVisibleInFolder(userId, child.getId())).thenReturn(List.of(sourceFile));

        CopyItemResult result = transactionalService().copy(new CopyObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FOLDER, source.getId())),
                null,
                "127.0.0.1"
        )).results().getFirst();

        assertEquals(MoveObjectType.FOLDER, result.type());
        assertEquals(source.getId(), result.sourceId());
        verify(quotaService).addUsedBytes(userId, 23);
        verify(folderRepository).existsSiblingNamed(userId, null, "source");
        verify(folderRepository, never()).findByIdAndOwner_Id(isNull(), eq(userId));

        var savedFolders = org.mockito.ArgumentCaptor.forClass(FolderEntity.class);
        verify(folderRepository, times(2)).saveAndFlush(savedFolders.capture());
        FolderEntity copiedRoot = savedFolders.getAllValues().stream()
                .filter(copy -> copy.getParent() == null)
                .findFirst()
                .orElseThrow();
        FolderEntity copiedChild = savedFolders.getAllValues().stream()
                .filter(copy -> copy.getParent() != null)
                .findFirst()
                .orElseThrow();
        assertEquals("source (1)", copiedRoot.getName());
        assertEquals("/source (1)", copiedRoot.getFullPath());
        assertEquals(copiedRoot.getId(), copiedChild.getParent().getId());
        assertEquals("/source (1)/child", copiedChild.getFullPath());
        assertEquals(23, copiedRoot.getTotalSizeBytes());

        var savedLink = org.mockito.ArgumentCaptor.forClass(FileFolderLinkEntity.class);
        verify(linkRepository).saveAndFlush(savedLink.capture());
        assertEquals(copiedChild.getId(), savedLink.getValue().getFolder().getId());
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, null));
    }

    @Test
    void copiesActiveFolderTreeAndExcludesTrashedDescendantsAndFiles() {
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FolderEntity activeChild = folder(UUID.randomUUID(), source, "active", "/source/active");
        FolderEntity trashedChild = folder(UUID.randomUUID(), source, "trashed", "/source/trashed");
        FileEntity rootFile = file(UUID.randomUUID(), "root.txt", "files/root", 10, false);
        FileEntity trashedFile = file(UUID.randomUUID(), "trash.txt", "files/trash", 20, false);
        FileEntity nestedFile = file(UUID.randomUUID(), "nested.txt", "files/nested", 25, false);
        storage.seed(rootFile.getStorageObjectKey(), "root");
        storage.seed(trashedFile.getStorageObjectKey(), "trashed");
        storage.seed(nestedFile.getStorageObjectKey(), "nested");
        when(folderRepository.findByIdAndOwner_Id(source.getId(), userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByOwner_IdAndFullPathStartingWith(userId, "/source/"))
                .thenReturn(List.of(activeChild, trashedChild));
        when(trashRepository.findTrashedFolderPathsByOwnerId(userId)).thenReturn(List.of("/source/trashed"));
        when(trashRepository.findTrashedFileIdsByOwnerId(userId)).thenReturn(List.of(trashedFile.getId()));
        when(fileRepository.findVisibleInFolder(userId, source.getId())).thenReturn(List.of(rootFile, trashedFile));
        when(fileRepository.findVisibleInFolder(userId, activeChild.getId())).thenReturn(List.of(nestedFile));

        CopyItemResult result = transactionalService().copy(command(
                new ObjectReference(MoveObjectType.FOLDER, source.getId())
        )).results().getFirst();

        assertEquals(source.getId(), result.sourceId());
        verify(quotaService).addUsedBytes(userId, 35);
        verify(fileRepository, never()).findVisibleInFolder(userId, trashedChild.getId());

        var savedFolders = org.mockito.ArgumentCaptor.forClass(FolderEntity.class);
        verify(folderRepository, times(2)).saveAndFlush(savedFolders.capture());
        List<FolderEntity> copies = savedFolders.getAllValues();
        FolderEntity copiedRoot = copies.stream()
                .filter(copy -> copy.getParent().getId().equals(destinationId))
                .findFirst()
                .orElseThrow();
        FolderEntity copiedChild = copies.stream()
                .filter(copy -> copy.getParent().getId().equals(copiedRoot.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals("/target/source", copiedRoot.getFullPath());
        assertEquals("/target/source/active", copiedChild.getFullPath());
        assertEquals(35, copiedRoot.getTotalSizeBytes());
        assertEquals(25, copiedChild.getTotalSizeBytes());

        var savedFiles = org.mockito.ArgumentCaptor.forClass(FileEntity.class);
        verify(fileRepository, times(2)).saveAndFlush(savedFiles.capture());
        assertEquals(List.of("nested.txt", "root.txt"), savedFiles.getAllValues().stream()
                .map(FileEntity::getName)
                .sorted()
                .toList());
        assertTrue(savedFiles.getAllValues().stream()
                .noneMatch(copy -> copy.getId().equals(trashedFile.getId())));
    }

    @Test
    void copiesMultipleSelectedFilesInOneQuotaReservation() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        FileEntity first = file(firstId, "first.txt", "files/first", 11, false);
        FileEntity second = file(secondId, "second.txt", "files/second", 13, false);
        storage.seed(first.getStorageObjectKey(), "first");
        storage.seed(second.getStorageObjectKey(), "second");
        when(fileRepository.findByIdAndOwner_Id(firstId, userId)).thenReturn(Optional.of(first));
        when(fileRepository.findByIdAndOwner_Id(secondId, userId)).thenReturn(Optional.of(second));

        CopyObjectsResponse response = transactionalService().copy(command(
                new ObjectReference(MoveObjectType.FILE, firstId),
                new ObjectReference(MoveObjectType.FILE, secondId)
        ));

        assertEquals(2, response.results().size());
        assertNotEquals(response.results().get(0).id(), response.results().get(1).id());
        verify(quotaService).addUsedBytes(userId, 24);
        verify(fileRepository, times(2)).saveAndFlush(any(FileEntity.class));
        assertEquals(2, storage.storeCalls);
    }

    @Test
    void streamsFilesAtTheFourGibLimitUsingLongLengths() {
        UUID sourceId = UUID.randomUUID();
        FileEntity source = file(
                sourceId,
                "large.bin",
                "files/large",
                FileUploadService.MAX_FILE_SIZE_BYTES,
                false
        );
        storage.seed(source.getStorageObjectKey(), "stream");
        when(fileRepository.findByIdAndOwner_Id(sourceId, userId)).thenReturn(Optional.of(source));

        transactionalService().copy(command(new ObjectReference(MoveObjectType.FILE, sourceId)));

        assertEquals(FileUploadService.MAX_FILE_SIZE_BYTES, storage.lastStoredContentLength);
        verify(quotaService).addUsedBytes(userId, FileUploadService.MAX_FILE_SIZE_BYTES);
    }

    @Test
    void rejectsCopyingFolderIntoItselfOrDescendantBeforeWrites() {
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FolderEntity child = folder(UUID.randomUUID(), source, "child", "/source/child");
        when(folderRepository.findByIdAndOwner_Id(source.getId(), userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByIdAndOwner_Id(child.getId(), userId)).thenReturn(Optional.of(child));

        ObjectCopyException self = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(new CopyObjectsCommand(
                        userId,
                        List.of(new ObjectReference(MoveObjectType.FOLDER, source.getId())),
                        source.getId(),
                        "127.0.0.1"
                ))
        );
        ObjectCopyException descendant = assertThrows(ObjectCopyException.class, () ->
                transactionalService().copy(new CopyObjectsCommand(
                        userId,
                        List.of(new ObjectReference(MoveObjectType.FOLDER, source.getId())),
                        child.getId(),
                        "127.0.0.1"
                ))
        );

        assertEquals(ObjectCopyError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT, self.getError());
        assertEquals(ObjectCopyError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT, descendant.getError());
        assertEquals(0, storage.storeCalls);
        verify(quotaService, never()).addUsedBytes(any(UUID.class), anyLong());
        verify(folderRepository, never()).saveAndFlush(any());
    }
}
