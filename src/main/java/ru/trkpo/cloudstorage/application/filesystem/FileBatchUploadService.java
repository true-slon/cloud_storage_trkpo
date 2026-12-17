package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class FileBatchUploadService {

    private final FileUploadService fileUploadService;
    private final QuotaService quotaService;

    public FileBatchUploadService(FileUploadService fileUploadService, QuotaService quotaService) {
        this.fileUploadService = fileUploadService;
        this.quotaService = quotaService;
    }

    @Transactional
    public List<FileItemResponse> upload(List<UploadFileCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            throw new UploadException(UploadError.NO_FILES);
        }

        UUID userId = commands.getFirst().userId();
        UUID parentFolderId = commands.getFirst().parentFolderId();
        long totalSizeBytes = totalSizeBytes(commands, userId, parentFolderId);
        try {
            quotaService.ensureAvailable(userId, totalSizeBytes);
        } catch (StorageQuotaExceededException exception) {
            throw new UploadException(UploadError.STORAGE_QUOTA_EXCEEDED, exception);
        }

        return commands.stream()
                .map(fileUploadService::upload)
                .toList();
    }

    private static long totalSizeBytes(
            List<UploadFileCommand> commands,
            UUID userId,
            UUID parentFolderId
    ) {
        long total = 0;
        for (UploadFileCommand command : commands) {
            if (!Objects.equals(userId, command.userId())
                    || !Objects.equals(parentFolderId, command.parentFolderId())) {
                throw new UploadException(UploadError.INVALID_BATCH);
            }
            if (command.sizeBytes() < 0
                    || command.sizeBytes() > FileUploadService.MAX_FILE_SIZE_BYTES) {
                throw new UploadException(UploadError.FILE_TOO_LARGE);
            }
            try {
                total = Math.addExact(total, command.sizeBytes());
            } catch (ArithmeticException exception) {
                throw new UploadException(UploadError.STORAGE_QUOTA_EXCEEDED, exception);
            }
        }
        return total;
    }
}
