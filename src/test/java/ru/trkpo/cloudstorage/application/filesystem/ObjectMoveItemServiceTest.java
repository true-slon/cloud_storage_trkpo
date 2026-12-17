package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashResult;
import ru.trkpo.cloudstorage.application.trash.TrashError;
import ru.trkpo.cloudstorage.application.trash.TrashException;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ObjectMoveItemServiceTest {

    private final FileRepository fileRepository = mock(FileRepository.class);
    private final FileFolderLinkRepository linkRepository = mock(FileFolderLinkRepository.class);
    private final FolderRepository folderRepository = mock(FolderRepository.class);
    private final CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);
    private final ClockPort clock = mock(ClockPort.class);
    private final TrashService trashService = mock(TrashService.class);
    private final ObjectMoveItemService service = new ObjectMoveItemService(
            fileRepository,
            linkRepository,
            folderRepository,
            cacheInvalidator,
            clock,
            trashService
    );

    private static final String IP_ADDRESS = "203.0.113.10";

    private final UUID userId = UUID.randomUUID();
    private final UUID destinationId = UUID.randomUUID();
    private final FolderEntity destination = folder(destinationId, null, "target", "/target");

    @BeforeEach
    void setUp() {
        when(folderRepository.findByIdAndOwner_Id(destinationId, userId)).thenReturn(Optional.of(destination));
    }

    @Test
    void movesEveryFileLinkToOneDestinationAndUpdatesOnlyModificationDate() {
        UUID fileId = UUID.randomUUID();
        FolderEntity firstSource = folder(UUID.randomUUID(), null, "one", "/one");
        FolderEntity secondSource = folder(UUID.randomUUID(), null, "two", "/two");
        Instant createdAt = Instant.parse("2024-06-07T08:09:10Z");
        Instant updatedAt = Instant.parse("2025-06-07T08:09:10Z");
        UserEntity owner = mock(UserEntity.class);
        when(owner.getId()).thenReturn(userId);
        FileEntity file = new FileEntity(
                fileId,
                owner,
                "report.pdf",
                "application/pdf",
                1234,
                "checksum",
                "files/" + fileId,
                false,
                createdAt,
                updatedAt
        );
        FileFolderLinkEntity firstLink = link(fileId, firstSource.getId(), file, firstSource);
        FileFolderLinkEntity secondLink = link(fileId, secondSource.getId(), file, secondSource);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(firstLink, secondLink));
        Instant linkedAt = Instant.parse("2026-01-02T03:04:05Z");
        when(clock.now()).thenReturn(linkedAt);

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        verify(linkRepository).deleteAll(List.of(firstLink, secondLink));
        verify(linkRepository).saveAndFlush(any(FileFolderLinkEntity.class));
        verify(fileRepository).saveAndFlush(file);
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, firstSource.getId()));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, secondSource.getId()));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, destinationId));
        assertEquals("report.pdf", file.getName());
        assertEquals("application/pdf", file.getMimeType());
        assertEquals(1234, file.getSizeBytes());
        assertEquals("checksum", file.getChecksumSha256());
        assertEquals("files/" + fileId, file.getStorageObjectKey());
        assertEquals(createdAt, file.getCreatedAt());
        assertEquals(linkedAt, file.getUpdatedAt());
    }

    @Test
    void collapsesOtherLinksWhenDestinationIsAlreadyOneOfFileFolders() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = mock(FileEntity.class);
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        FileFolderLinkEntity destinationLink = link(fileId, destinationId, file, destination);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(file.isDeleted()).thenReturn(false);
        when(file.getName()).thenReturn("report.pdf");
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink, destinationLink));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        verify(linkRepository).deleteAll(List.of(sourceLink));
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void movingFileAlreadyOnlyInDestinationIsUnchanged() {
        UUID fileId = UUID.randomUUID();
        FileEntity file = mock(FileEntity.class);
        FileFolderLinkEntity destinationLink = link(fileId, destinationId, file, destination);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(file.isDeleted()).thenReturn(false);
        when(file.getName()).thenReturn("report.pdf");
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(destinationLink));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.UNCHANGED, status);
        verify(file, never()).markModified(any());
        verifyNoInteractions(cacheInvalidator);
        verify(linkRepository, never()).deleteAll(any());
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void reportsFileNameConflictWithoutChangingEitherFile() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        UserEntity owner = mock(UserEntity.class);
        when(owner.getId()).thenReturn(userId);
        FileEntity movingFile = new FileEntity(
                fileId, owner, "report.pdf", "application/pdf", 10, null, "files/" + fileId,
                false, Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-01-01T00:00:00Z")
        );
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), movingFile, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(movingFile));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(folderRepository.existsSiblingNamed(userId, destinationId, "report.pdf")).thenReturn(false);
        when(fileRepository.existsInFolderWithNameExcludingFile(
                userId, destinationId, "report.pdf", fileId
        )).thenReturn(true);

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.CONFLICT, status);
        assertEquals("report.pdf", movingFile.getName());
        verify(linkRepository, never()).deleteAll(any());
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
        verify(fileRepository, never()).saveAndFlush(any());
        verifyNoInteractions(cacheInvalidator);
    }

    @Test
    void skipsConflictingFileWithoutChangingIt() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = mock(FileEntity.class);
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(file.isDeleted()).thenReturn(false);
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.SKIP, null),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.SKIPPED, status);
        verify(linkRepository, never()).deleteAll(any());
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
        verify(fileRepository, never()).saveAndFlush(any());
        verifyNoInteractions(cacheInvalidator);
    }

    @Test
    void replaceSendsConflictingFileToTrashBeforeMovingTheFile() {
        UUID fileId = UUID.randomUUID();
        UUID conflictingFileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = fileEntity(fileId, "report.pdf");
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(fileRepository.findIdsInFolderWithNameExcludingFile(
                userId, destinationId, "report.pdf", fileId
        )).thenReturn(List.of(conflictingFileId));
        when(trashService.moveToTrash(any())).thenReturn(new MoveToTrashResult(1));
        when(clock.now()).thenReturn(Instant.parse("2026-01-02T03:04:05Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.REPLACE, null),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        InOrder order = inOrder(trashService, linkRepository);
        order.verify(trashService).moveToTrash(
                new MoveToTrashCommand(userId, List.of(conflictingFileId), List.of(), IP_ADDRESS)
        );
        order.verify(linkRepository).deleteAll(List.of(sourceLink));
        order.verify(linkRepository).saveAndFlush(any(FileFolderLinkEntity.class));
        assertEquals("report.pdf", file.getName());
    }

    @Test
    void replaceSendsConflictingFolderToTrashWhenMovingAFile() {
        UUID fileId = UUID.randomUUID();
        UUID conflictingFolderId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FolderEntity conflictingFolder = folder(conflictingFolderId, destination, "report.pdf", "/target/report.pdf");
        FileEntity file = fileEntity(fileId, "report.pdf");
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(folderRepository.findSiblingsNamed(userId, destinationId, "report.pdf"))
                .thenReturn(List.of(conflictingFolder));
        when(clock.now()).thenReturn(Instant.parse("2026-01-02T03:04:05Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.REPLACE, null),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        verify(trashService).moveToTrash(
                new MoveToTrashCommand(userId, List.of(), List.of(conflictingFolderId), IP_ADDRESS)
        );
        verify(linkRepository).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void replaceWithoutConflictBehavesLikeOrdinaryMove() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = fileEntity(fileId, "report.pdf");
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(clock.now()).thenReturn(Instant.parse("2026-01-02T03:04:05Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.REPLACE, null),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        verifyNoInteractions(trashService);
        verify(linkRepository).deleteAll(List.of(sourceLink));
        verify(linkRepository).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void replaceSendsConflictingFolderAndFileToTrashWhenMovingAFolder() {
        UUID folderId = UUID.randomUUID();
        UUID conflictingFolderId = UUID.randomUUID();
        UUID conflictingFileId = UUID.randomUUID();
        FolderEntity source = folder(folderId, null, "reports", "/reports");
        FolderEntity conflictingFolder = folder(conflictingFolderId, destination, "reports", "/target/reports");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));
        when(folderRepository.findSiblingsNamedExcludingFolder(userId, destinationId, "reports", folderId))
                .thenReturn(List.of(conflictingFolder));
        when(fileRepository.findIdsInFolderWithName(userId, destinationId, "reports"))
                .thenReturn(List.of(conflictingFileId));
        when(clock.now()).thenReturn(Instant.parse("2026-02-03T04:05:06Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId, MoveConflictResolution.REPLACE, null),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        InOrder order = inOrder(trashService, folderRepository);
        order.verify(trashService).moveToTrash(new MoveToTrashCommand(
                userId, List.of(conflictingFileId), List.of(conflictingFolderId), IP_ADDRESS
        ));
        order.verify(folderRepository).saveAllAndFlush(any());
        assertEquals("/target/reports", source.getFullPath());
        assertEquals(destination, source.getParent());
    }

    @Test
    void replaceKeepsConflictWhenTheReplacedFolderContainsTheMovedFolder() {
        UUID folderId = UUID.randomUUID();
        FolderEntity outer = folder(UUID.randomUUID(), destination, "docs", "/target/docs");
        FolderEntity inner = folder(folderId, outer, "docs", "/target/docs/docs");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(inner));
        when(folderRepository.findSiblingsNamedExcludingFolder(userId, destinationId, "docs", folderId))
                .thenReturn(List.of(outer));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId, MoveConflictResolution.REPLACE, null),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.CONFLICT, status);
        verifyNoInteractions(trashService);
        verify(folderRepository, never()).saveAllAndFlush(any());
        verifyNoInteractions(cacheInvalidator);
    }

    @Test
    void replaceMapsTrashFailureToMoveError() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = fileEntity(fileId, "report.pdf");
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(fileRepository.findIdsInFolderWithNameExcludingFile(
                userId, destinationId, "report.pdf", fileId
        )).thenReturn(List.of(UUID.randomUUID()));
        when(trashService.moveToTrash(any())).thenThrow(new TrashException(TrashError.FILE_NOT_FOUND));

        ObjectMoveException exception = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.REPLACE, null),
                destinationId,
                IP_ADDRESS
        ));

        assertEquals(ObjectMoveError.OBJECT_NOT_FOUND, exception.getError());
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void doesNotTouchTrashForPlainConflictOrRename() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = fileEntity(fileId, "report.pdf");
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(fileRepository.existsInFolderWithNameExcludingFile(
                userId, destinationId, "report.pdf", fileId
        )).thenReturn(true);

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.CONFLICT, status);
        verifyNoInteractions(trashService);
    }

    @Test
    void renamesFileAndMovesItToDestination() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        UserEntity owner = mock(UserEntity.class);
        when(owner.getId()).thenReturn(userId);
        FileEntity file = new FileEntity(
                fileId, owner, "report.pdf", "application/pdf", 10, null, "files/" + fileId,
                false, Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-01-01T00:00:00Z")
        );
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        Instant renamedAt = Instant.parse("2026-02-03T04:05:06Z");
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(clock.now()).thenReturn(renamedAt);

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.RENAME, "renamed.pdf"),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        assertEquals("renamed.pdf", file.getName());
        assertEquals(renamedAt, file.getUpdatedAt());
        verify(fileRepository).saveAndFlush(file);
        verify(linkRepository).deleteAll(List.of(sourceLink));
        verify(linkRepository).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void rejectsPathAsRenamedFileName() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = mock(FileEntity.class);
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(file.isDeleted()).thenReturn(false);
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));

        ObjectMoveException exception = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.RENAME, "../escape"),
                destinationId,
                IP_ADDRESS
        ));

        assertEquals(ObjectMoveError.INVALID_REQUEST, exception.getError());
        verify(linkRepository, never()).deleteAll(any());
        verify(fileRepository, never()).saveAndFlush(any());
    }

    @Test
    void invalidatesRootListingWhenMovingAnUnlinkedFile() {
        UUID fileId = UUID.randomUUID();
        FileEntity file = mock(FileEntity.class);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(file.isDeleted()).thenReturn(false);
        when(file.getName()).thenReturn("report.pdf");
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of());

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, null));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, destinationId));
    }

    @Test
    void movesFolderAndRewritesEveryDescendantPath() {
        UUID sourceParentId = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2020-02-03T04:05:06Z");
        FolderEntity sourceParent = folder(sourceParentId, null, "old", "/old");
        FolderEntity source = folder(folderId, sourceParent, "reports", "/old/reports", createdAt);
        FolderEntity child = folder(UUID.randomUUID(), source, "2025", "/old/reports/2025", createdAt);
        FolderEntity grandchild = folder(UUID.randomUUID(), child, "final", "/old/reports/2025/final", createdAt);
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByOwner_IdAndFullPathStartingWith(userId, "/old/reports/"))
                .thenReturn(List.of(child, grandchild));
        when(clock.now()).thenReturn(Instant.parse("2026-02-03T04:05:06Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        assertEquals(destination, source.getParent());
        assertEquals("/target/reports", source.getFullPath());
        assertEquals("/target/reports/2025", child.getFullPath());
        assertEquals("/target/reports/2025/final", grandchild.getFullPath());
        assertEquals(createdAt, source.getCreatedAt());
        assertEquals(createdAt, child.getCreatedAt());
        assertEquals(Instant.parse("2026-02-03T04:05:06Z"), source.getUpdatedAt());
        verify(folderRepository).saveAllAndFlush(List.of(source, child, grandchild));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, sourceParentId));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, destinationId));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, folderId));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, child.getId()));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, grandchild.getId()));
    }

    @Test
    void detectsFolderNameConflictInDestinationWithoutChangingFolder() {
        UUID folderId = UUID.randomUUID();
        FolderEntity source = folder(folderId, null, "reports", "/reports");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));
        when(folderRepository.existsSiblingNamedExcludingFolder(
                userId, destinationId, "reports", folderId
        )).thenReturn(true);

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.CONFLICT, status);
        assertEquals("/reports", source.getFullPath());
        verify(folderRepository, never()).saveAllAndFlush(any());
        verifyNoInteractions(cacheInvalidator);
    }

    @Test
    void renamesFolderAndRewritesItsDescendantPaths() {
        UUID folderId = UUID.randomUUID();
        FolderEntity source = folder(folderId, null, "reports", "/reports");
        FolderEntity child = folder(UUID.randomUUID(), source, "2025", "/reports/2025");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByOwner_IdAndFullPathStartingWith(userId, "/reports/"))
                .thenReturn(List.of(child));
        when(clock.now()).thenReturn(Instant.parse("2026-02-03T04:05:06Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId, MoveConflictResolution.RENAME, "reports-copy"),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        assertEquals("reports-copy", source.getName());
        assertEquals("/target/reports-copy", source.getFullPath());
        assertEquals("/target/reports-copy/2025", child.getFullPath());
        verify(folderRepository).saveAllAndFlush(List.of(source, child));
    }

    @Test
    void rejectsMovingFolderIntoItsDescendant() {
        UUID folderId = UUID.randomUUID();
        FolderEntity source = folder(folderId, null, "parent", "/parent");
        FolderEntity descendant = folder(destinationId, source, "child", "/parent/child");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByIdAndOwner_Id(destinationId, userId)).thenReturn(Optional.of(descendant));

        ObjectMoveException exception = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                destinationId,
                IP_ADDRESS
        ));

        assertEquals(ObjectMoveError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT, exception.getError());
        verify(folderRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void returnsUnchangedWhenFolderAlreadyHasDestinationAsParent() {
        UUID folderId = UUID.randomUUID();
        FolderEntity source = folder(folderId, destination, "child", "/target/child");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                destinationId,
                IP_ADDRESS
        );

        assertEquals(ObjectMoveStatus.UNCHANGED, status);
        verify(folderRepository, never()).findByOwner_IdAndFullPathStartingWith(eq(userId), any());
        verifyNoInteractions(cacheInvalidator);
    }

    @Test
    void distinguishesForeignObjectsFromMissingObjectsAndTargets() {
        UUID foreignFolderId = UUID.randomUUID();
        when(folderRepository.findByIdAndOwner_Id(foreignFolderId, userId)).thenReturn(Optional.empty());
        when(folderRepository.existsById(foreignFolderId)).thenReturn(true);
        ObjectMoveException foreign = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, foreignFolderId),
                destinationId,
                IP_ADDRESS
        ));
        assertEquals(ObjectMoveError.ACCESS_DENIED, foreign.getError());

        UUID missingFileId = UUID.randomUUID();
        when(fileRepository.findByIdAndOwner_Id(missingFileId, userId)).thenReturn(Optional.empty());
        when(fileRepository.existsById(missingFileId)).thenReturn(false);
        ObjectMoveException missing = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, missingFileId),
                destinationId,
                IP_ADDRESS
        ));
        assertEquals(ObjectMoveError.OBJECT_NOT_FOUND, missing.getError());

        UUID missingDestinationId = UUID.randomUUID();
        when(folderRepository.findByIdAndOwner_Id(missingDestinationId, userId)).thenReturn(Optional.empty());
        when(folderRepository.existsById(missingDestinationId)).thenReturn(false);
        ObjectMoveException missingTarget = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, missingFileId),
                missingDestinationId,
                IP_ADDRESS
        ));
        assertEquals(ObjectMoveError.TARGET_FOLDER_NOT_FOUND, missingTarget.getError());
    }

    @Test
    void rejectsMovingFolderIntoItself() {
        UUID folderId = UUID.randomUUID();
        FolderEntity source = folder(folderId, null, "parent", "/parent");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));

        ObjectMoveException exception = assertThrows(ObjectMoveException.class, () -> service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                folderId,
                IP_ADDRESS
        ));

        assertEquals(ObjectMoveError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT, exception.getError());
        verify(folderRepository, never()).saveAllAndFlush(any());
    }

    private FileEntity fileEntity(UUID fileId, String name) {
        UserEntity owner = mock(UserEntity.class);
        when(owner.getId()).thenReturn(userId);
        return new FileEntity(
                fileId, owner, name, "application/pdf", 10, null, "files/" + fileId,
                false, Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-01-01T00:00:00Z")
        );
    }

    private static FileFolderLinkEntity link(
            UUID fileId,
            UUID folderId,
            FileEntity file,
            FolderEntity folder
    ) {
        return new FileFolderLinkEntity(
                new FileFolderLinkId(fileId, folderId),
                file,
                folder,
                Instant.parse("2025-01-01T00:00:00Z")
        );
    }

    private FolderEntity folder(UUID id, FolderEntity parent, String name, String path) {
        return folder(id, parent, name, path, Instant.parse("2020-01-01T00:00:00Z"));
    }

    private FolderEntity folder(
            UUID id,
            FolderEntity parent,
            String name,
            String path,
            Instant createdAt
    ) {
        UserEntity owner = mock(UserEntity.class);
        when(owner.getId()).thenReturn(userId);
        return new FolderEntity(
                id,
                owner,
                parent,
                name,
                path,
                0,
                createdAt,
                createdAt
        );
    }

    @Test
    void replacesFileAtRootBeforeRemovingSourceLink() {
        UUID fileId = UUID.randomUUID();
        UUID conflict = UUID.randomUUID();
        FileEntity file = fileEntity(fileId, "report.pdf");
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        var sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));
        when(fileRepository.findRootConflicts(userId, "report.pdf", fileId))
                .thenReturn(List.of(conflict)).thenReturn(List.of());
        when(trashService.moveToTrash(any())).thenReturn(new MoveToTrashResult(1));

        var status = service.move(userId,
                new ObjectReference(MoveObjectType.FILE, fileId, MoveConflictResolution.REPLACE, null),
                null, IP_ADDRESS);

        assertEquals(ObjectMoveStatus.MOVED, status);
        InOrder order = inOrder(trashService, linkRepository);
        order.verify(trashService).moveToTrash(
                new MoveToTrashCommand(userId, List.of(conflict), List.of(), IP_ADDRESS));
        order.verify(linkRepository).deleteAll(List.of(sourceLink));
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void movesFileIntoRootByRemovingItsFolderLinks() {
        UUID fileId = UUID.randomUUID();
        FolderEntity source = folder(UUID.randomUUID(), null, "source", "/source");
        FileEntity file = fileEntity(fileId, "report.pdf");
        FileFolderLinkEntity sourceLink = link(fileId, source.getId(), file, source);
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of(sourceLink));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                null, "127.0.0.1"
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        verify(linkRepository).deleteAll(List.of(sourceLink));
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, source.getId()));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, null));
    }

    @Test
    void movingFileAlreadyInRootToRootIsUnchanged() {
        UUID fileId = UUID.randomUUID();
        FileEntity file = fileEntity(fileId, "report.pdf");
        when(fileRepository.findByIdAndOwner_Id(fileId, userId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of());

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FILE, fileId),
                null, "127.0.0.1"
        );

        assertEquals(ObjectMoveStatus.UNCHANGED, status);
        verifyNoInteractions(cacheInvalidator);
        verify(linkRepository, never()).deleteAll(any());
        verify(linkRepository, never()).saveAndFlush(any(FileFolderLinkEntity.class));
    }

    @Test
    void movesFolderIntoRootAndRewritesEveryDescendantPath() {
        UUID sourceParentId = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2020-02-03T04:05:06Z");
        FolderEntity sourceParent = folder(sourceParentId, null, "old", "/old");
        FolderEntity source = folder(folderId, sourceParent, "reports", "/old/reports", createdAt);
        FolderEntity child = folder(UUID.randomUUID(), source, "2025", "/old/reports/2025", createdAt);
        FolderEntity grandchild = folder(UUID.randomUUID(), child, "final", "/old/reports/2025/final", createdAt);
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));
        when(folderRepository.findByOwner_IdAndFullPathStartingWith(userId, "/old/reports/"))
                .thenReturn(List.of(child, grandchild));
        when(clock.now()).thenReturn(Instant.parse("2026-02-03T04:05:06Z"));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                null, "127.0.0.1"
        );

        assertEquals(ObjectMoveStatus.MOVED, status);
        assertNull(source.getParent());
        assertEquals("/reports", source.getFullPath());
        assertEquals("/reports/2025", child.getFullPath());
        assertEquals("/reports/2025/final", grandchild.getFullPath());
        verify(folderRepository).saveAllAndFlush(List.of(source, child, grandchild));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, sourceParentId));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, null));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, folderId));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, child.getId()));
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(userId, grandchild.getId()));
    }

    @Test
    void movingFolderAlreadyInRootToRootIsUnchanged() {
        UUID folderId = UUID.randomUUID();
        FolderEntity source = folder(folderId, null, "reports", "/reports");
        when(folderRepository.findByIdAndOwner_Id(folderId, userId)).thenReturn(Optional.of(source));

        ObjectMoveStatus status = service.move(
                userId,
                new ObjectReference(MoveObjectType.FOLDER, folderId),
                null, "127.0.0.1"
        );

        assertEquals(ObjectMoveStatus.UNCHANGED, status);
        verify(folderRepository, never()).findByOwner_IdAndFullPathStartingWith(eq(userId), any());
        verify(folderRepository, never()).saveAllAndFlush(any());
        verifyNoInteractions(cacheInvalidator);
    }
}
