package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RenameServiceTest {

    private final FileRepository fileRepository = mock(FileRepository.class);
    private final FileFolderLinkRepository linkRepository = mock(FileFolderLinkRepository.class);
    private final FolderRepository folderRepository = mock(FolderRepository.class);
    private final NameService nameService = mock(NameService.class);
    private final FileTypeDetector fileTypeDetector = mock(FileTypeDetector.class);
    private final FolderListingStorage listings = mock(FolderListingStorage.class);
    private final ClockPort clock = mock(ClockPort.class);
    private final OperationLogService operationLogService = mock(OperationLogService.class);

    private final RenameService renameService = new RenameService(
            mock(UserStorage.class),
            new FileStorage(fileRepository, linkRepository),
            new FolderStorage(folderRepository, fileRepository),
            nameService,
            fileTypeDetector,
            listings,
            clock,
            operationLogService
    );

    private final UUID userId = UUID.randomUUID();
    private final UUID fileId = UUID.randomUUID();
    private final Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
    private final Instant originalUpdatedAt = Instant.parse("2026-01-02T00:00:00Z");
    private final Instant changedAt = Instant.parse("2026-01-03T00:00:00Z");
    private final UserEntity owner = new UserEntity(
            userId,
            "user@example.com",
            "hash",
            "User",
            10_000,
            createdAt
    );

    private FileEntity file;

    @BeforeEach
    void setUp() {
        file = new FileEntity(
                fileId,
                owner,
                "report.pdf",
                "application/pdf",
                1234,
                null,
                "files/" + fileId,
                false,
                createdAt,
                originalUpdatedAt
        );
        when(fileRepository.findById(fileId)).thenReturn(Optional.of(file));
        when(linkRepository.findByFile_Id(fileId)).thenReturn(List.of());
        when(fileRepository.saveAndFlush(any(FileEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void renamesFileAndKeepsMimeTypeWhenExtensionChanges() {
        when(nameService.validateAndAssertUnique(
                userId,
                null,
                "report.docx",
                ObjectType.FILE,
                ObjectType.FILE,
                fileId
        )).thenReturn("report.docx");
        when(fileTypeDetector.detectByName("report.docx"))
                .thenReturn("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        when(clock.now()).thenReturn(changedAt);

        RenameDTOs.RenamedFileResponse response =
                renameService.renameFile(userId, fileId, "report.docx", "127.0.0.1");

        assertEquals("report.docx", file.getName());
        assertEquals("application/pdf", file.getMimeType());
        assertEquals("application/pdf", response.mimeType());
        assertEquals(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                response.nameMimeType()
        );
        assertEquals(createdAt, file.getCreatedAt());
        assertEquals(changedAt, file.getUpdatedAt());
        assertEquals(1234, file.getSizeBytes());
        assertEquals("report", response.fileName());
        assertEquals("docx", response.fileExtension());
        verify(fileRepository).saveAndFlush(file);
        verify(listings).invalidate(userId, null);
    }

    @Test
    void sameNameDoesNotPersistOrChangeTimestamp() {
        RenameDTOs.RenamedFileResponse response =
                renameService.renameFile(userId, fileId, " report.pdf ", "127.0.0.1");

        assertEquals("/report.pdf", response.fullPath());
        assertEquals(originalUpdatedAt, file.getUpdatedAt());
        verify(fileRepository, never()).saveAndFlush(any(FileEntity.class));
        verify(nameService, never()).validateAndAssertUnique(
                any(),
                any(),
                any(),
                any(),
                any(),
                any()
        );
        verify(clock, never()).now();
    }

    @Test
    void renamingFolderUpdatesPathAndInvalidatesFolderListings() {
        UUID folderId = UUID.randomUUID();
        UUID childId = UUID.randomUUID();
        FolderEntity folder = new FolderEntity(
                folderId,
                owner,
                null,
                "old",
                "/old",
                0,
                createdAt,
                originalUpdatedAt
        );
        FolderEntity child = new FolderEntity(
                childId,
                owner,
                folder,
                "nested",
                "/old/nested",
                0,
                createdAt,
                originalUpdatedAt
        );
        when(folderRepository.findById(folderId)).thenReturn(Optional.of(folder));
        when(nameService.validateAndAssertUnique(
                userId,
                null,
                "new",
                ObjectType.FOLDER,
                ObjectType.FOLDER,
                folderId
        )).thenReturn("new");
        when(folderRepository.findByOwner_IdAndFullPathStartingWith(userId, "/old/"))
                .thenReturn(List.of(child));
        when(clock.now()).thenReturn(changedAt);

        FolderItemResponse response =
                renameService.renameFolder(userId, folderId, "new", "127.0.0.1");

        assertEquals("new", response.folderName());
        assertEquals("/new", response.fullPath());
        assertEquals(changedAt, response.updatedAt());
        verify(folderRepository).replacePathPrefix(userId, "/old/", "/new/", 5, 6);
        verify(listings).invalidate(userId, folderId);
        verify(listings).invalidate(userId, childId);
        verify(listings).invalidate(userId, null);
    }

    @Test
    void nameConflictPreventsFolderRename() {
        UUID folderId = UUID.randomUUID();
        FolderEntity folder = new FolderEntity(
                folderId,
                owner,
                null,
                "old",
                "/old",
                0,
                createdAt,
                originalUpdatedAt
        );
        when(folderRepository.findById(folderId)).thenReturn(Optional.of(folder));
        when(nameService.validateAndAssertUnique(
                eq(userId),
                isNull(),
                eq("occupied"),
                eq(ObjectType.FOLDER),
                eq(ObjectType.FOLDER),
                eq(folderId)
        )).thenThrow(new FolderException(FolderError.NAME_CONFLICT));

        assertThrows(
                FolderException.class,
                () -> renameService.renameFolder(userId, folderId, "occupied", "127.0.0.1")
        );

        assertEquals("old", folder.getName());
        assertEquals("/old", folder.getFullPath());
        verify(folderRepository, never()).replacePathPrefix(any(), any(), any(), anyInt(), anyInt());
    }
}
