package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileBatchUploadServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2025-01-02T03:04:05Z");

    @Mock
    private FileUploadService fileUploadService;
    @Mock
    private QuotaService quotaService;

    private FileBatchUploadService fileBatchUploadService;

    @BeforeEach
    void setUp() {
        fileBatchUploadService = new FileBatchUploadService(fileUploadService, quotaService);
    }

    @Test
    void checksAggregateSizeBeforeUploadingEveryFile() {
        var first = command("first.txt", 10);
        var second = command("second.txt", 20);
        var firstResponse = response("first.txt", 10);
        var secondResponse = response("second.txt", 20);
        when(fileUploadService.upload(first)).thenReturn(firstResponse);
        when(fileUploadService.upload(second)).thenReturn(secondResponse);

        var result = fileBatchUploadService.upload(List.of(first, second));

        verify(quotaService).ensureAvailable(USER_ID, 30);
        assertThat(result).containsExactly(firstResponse, secondResponse);
    }

    @Test
    void rejectsBatchBeforeStartingAnyFileWhenAggregateDoesNotFit() {
        var commands = List.of(command("first.txt", 10), command("second.txt", 20));
        doThrow(new StorageQuotaExceededException())
                .when(quotaService).ensureAvailable(USER_ID, 30);

        assertThatThrownBy(() -> fileBatchUploadService.upload(commands))
                .isInstanceOf(UploadException.class)
                .extracting(exception -> ((UploadException) exception).getError())
                .isEqualTo(UploadError.STORAGE_QUOTA_EXCEEDED);

        verifyNoInteractions(fileUploadService);
    }

    @Test
    void rejectsEmptyBatchWithoutCheckingQuota() {
        assertThatThrownBy(() -> fileBatchUploadService.upload(List.of()))
                .isInstanceOf(UploadException.class)
                .extracting(exception -> ((UploadException) exception).getError())
                .isEqualTo(UploadError.NO_FILES);

        verifyNoInteractions(quotaService, fileUploadService);
    }

    @Test
    void rejectsOversizedFileBeforeCheckingQuotaOrStartingBatch() {
        var oversized = command("large.bin", FileUploadService.MAX_FILE_SIZE_BYTES + 1);

        assertThatThrownBy(() -> fileBatchUploadService.upload(List.of(oversized)))
                .isInstanceOf(UploadException.class)
                .extracting(exception -> ((UploadException) exception).getError())
                .isEqualTo(UploadError.FILE_TOO_LARGE);

        verifyNoInteractions(quotaService, fileUploadService);
    }

    private static UploadFileCommand command(String name, long sizeBytes) {
        return new UploadFileCommand(
                USER_ID,
                null,
                name,
                "text/plain",
                sizeBytes,
                InputStream::nullInputStream,
                "127.0.0.1"
        );
    }

    private static FileItemResponse response(String name, long sizeBytes) {
        int separator = name.lastIndexOf('.');
        return new FileItemResponse(
                UUID.randomUUID(),
                name.substring(0, separator),
                name.substring(separator + 1),
                "text/plain",
                sizeBytes,
                "DOCUMENT",
                "PENDING",
                null,
                "/" + name,
                NOW,
                NOW
        );
    }
}
