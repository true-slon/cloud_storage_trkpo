package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileUploadServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID FILE_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2025-01-02T03:04:05Z");

    @Mock
    private FileRepository fileRepository;
    @Mock
    private FileFolderLinkRepository fileFolderLinkRepository;
    @Mock
    private FolderRepository folderRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private StoragePort storagePort;
    @Mock
    private QuotaService quotaService;
    @Mock
    private CacheInvalidator cacheInvalidator;
    @Mock
    private IdGeneratorPort idGenerator;
    @Mock
    private ClockPort clock;
    @Mock
    private OperationLogService operationLogService;

    private FileUploadService fileUploadService;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        fileUploadService = new FileUploadService(
                fileRepository,
                fileFolderLinkRepository,
                folderRepository,
                userRepository,
                storagePort,
                quotaService,
                cacheInvalidator,
                idGenerator,
                clock,
                operationLogService
        );
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void streamsFileAndPersistsMetadataAtRoot() {
        byte[] bytes = "file contents".getBytes(StandardCharsets.UTF_8);
        var content = new ByteArrayInputStream(bytes);
        when(fileRepository.existsAtRootWithName(USER_ID, "notes.txt")).thenReturn(false);
        when(idGenerator.nextId()).thenReturn(FILE_ID);
        when(clock.now()).thenReturn(NOW);

        var response = fileUploadService.upload(new UploadFileCommand(
                USER_ID,
                null,
                "notes.txt",
                null,
                bytes.length,
                () -> content,
                "127.0.0.1"
        ));

        assertThat(response.id()).isEqualTo(FILE_ID);
        assertThat(response.fileName()).isEqualTo("notes");
        assertThat(response.fileExtension()).isEqualTo("txt");
        assertThat(response.fileSizeBytes()).isEqualTo(bytes.length);
        assertThat(response.fullPath()).isEqualTo("/notes.txt");
        verify(storagePort).store(
                "files/" + FILE_ID,
                content,
                bytes.length,
                "application/octet-stream"
        );
        verify(quotaService).addUsedBytes(USER_ID, bytes.length);
        var fileCaptor = ArgumentCaptor.forClass(FileEntity.class);
        verify(fileRepository).saveAndFlush(fileCaptor.capture());
        assertThat(fileCaptor.getValue().getId()).isEqualTo(FILE_ID);
        assertThat(fileCaptor.getValue().getName()).isEqualTo("notes.txt");
        assertThat(fileCaptor.getValue().getStorageObjectKey()).isEqualTo("files/" + FILE_ID);
        verify(fileFolderLinkRepository, never()).saveAndFlush(any());
        verify(cacheInvalidator).evictAfterCommit(FolderService.cacheKey(USER_ID, null));
    }

    @Test
    void rejectsFilesLargerThanFourGiBBeforeQuotaOrStorageOperations() {
        assertThatThrownBy(() -> fileUploadService.upload(new UploadFileCommand(
                        USER_ID,
                        null,
                        "large.bin",
                        "application/octet-stream",
                        FileUploadService.MAX_FILE_SIZE_BYTES + 1,
                        () -> new ByteArrayInputStream(new byte[0]),
                        "127.0.0.1"
                )))
                .isInstanceOf(UploadException.class)
                .extracting(exception -> ((UploadException) exception).getError())
                .isEqualTo(UploadError.FILE_TOO_LARGE);
        verifyNoInteractions(quotaService, storagePort);
    }

    @Test
    void quotaFailureDoesNotStoreObject() {
        when(fileRepository.existsAtRootWithName(USER_ID, "notes.txt")).thenReturn(false);
        doThrow(new StorageQuotaExceededException())
                .when(quotaService).addUsedBytes(eq(USER_ID), eq(13L));

        assertThatThrownBy(() -> fileUploadService.upload(new UploadFileCommand(
                USER_ID,
                null,
                "notes.txt",
                "text/plain",
                13,
                () -> new ByteArrayInputStream(new byte[13]),
                "127.0.0.1"
        )))
                .isInstanceOf(UploadException.class)
                .extracting(exception -> ((UploadException) exception).getError())
                .isEqualTo(UploadError.STORAGE_QUOTA_EXCEEDED);

        verify(storagePort, never()).store(any(), any(), anyLong(), any());
    }

    @Test
    void removesStoredObjectWhenTheDatabaseTransactionRollsBack() {
        when(fileRepository.existsAtRootWithName(USER_ID, "notes.txt")).thenReturn(false);
        when(idGenerator.nextId()).thenReturn(FILE_ID);
        when(clock.now()).thenReturn(NOW);
        fileUploadService.upload(new UploadFileCommand(
                USER_ID,
                null,
                "notes.txt",
                "text/plain",
                1,
                () -> new ByteArrayInputStream(new byte[]{1}),
                "127.0.0.1"
        ));

        TransactionSynchronizationManager.getSynchronizations().forEach(
                synchronization -> synchronization.afterCompletion(
                        org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK
                )
        );

        verify(storagePort).delete("files/" + FILE_ID);
    }
}
