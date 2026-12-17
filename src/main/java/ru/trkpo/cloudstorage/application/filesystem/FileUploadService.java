package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.ContentTypeDetector;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.application.preview.FileUploadedEvent;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.io.IOException;
import java.io.PushbackInputStream;
import java.time.Instant;
import java.util.UUID;

@Service
public class FileUploadService {

    public static final long MAX_FILE_SIZE_BYTES = 4L * 1024 * 1024 * 1024;
    private static final int MAX_NAME_CODE_POINTS = 255;
    private static final int MAX_MIME_TYPE_LENGTH = 255;
    private static final int CONTENT_TYPE_PREFIX_BYTES = 8192;
    private static final String DEFAULT_MIME_TYPE = "application/octet-stream";

    private final FileRepository fileRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final FolderRepository folderRepository;
    private final UserRepository userRepository;
    private final StoragePort storagePort;
    private final QuotaService quotaService;
    private final CacheInvalidator cacheInvalidator;
    private final ContentTypeDetector contentTypeDetector;
    private final ApplicationEventPublisher eventPublisher;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;

    public FileUploadService(
            FileRepository fileRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            FolderRepository folderRepository,
            UserRepository userRepository,
            StoragePort storagePort,
            QuotaService quotaService,
            CacheInvalidator cacheInvalidator,
            ContentTypeDetector contentTypeDetector,
            ApplicationEventPublisher eventPublisher,
            IdGeneratorPort idGenerator,
            ClockPort clock,
            OperationLogService operationLogService
    ) {
        this.fileRepository = fileRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.folderRepository = folderRepository;
        this.userRepository = userRepository;
        this.storagePort = storagePort;
        this.quotaService = quotaService;
        this.cacheInvalidator = cacheInvalidator;
        this.contentTypeDetector = contentTypeDetector;
        this.eventPublisher = eventPublisher;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public FileItemResponse upload(UploadFileCommand command) {
        userRepository.lockOwner(command.userId());
        String name = validateName(command.originalFilename());
        if (command.sizeBytes() < 0 || command.sizeBytes() > MAX_FILE_SIZE_BYTES) {
            throw new UploadException(UploadError.FILE_TOO_LARGE);
        }

        FolderEntity folder = command.parentFolderId() == null
                ? null
                : requireOwnedFolder(command.parentFolderId(), command.userId());
        if (hasNameConflict(command.userId(), folder, name)) {
            throw new UploadException(UploadError.NAME_CONFLICT);
        }

        try {
            quotaService.addUsedBytes(command.userId(), command.sizeBytes());
        } catch (StorageQuotaExceededException exception) {
            throw new UploadException(UploadError.STORAGE_QUOTA_EXCEEDED, exception);
        }

        UUID fileId = idGenerator.nextId();
        String storageKey = "files/" + fileId;
        String mimeType;
        try (var content = command.content().open()) {
            var replayableContent = new PushbackInputStream(content, CONTENT_TYPE_PREFIX_BYTES);
            byte[] prefix = replayableContent.readNBytes(CONTENT_TYPE_PREFIX_BYTES);
            replayableContent.unread(prefix);
            mimeType = detectedContentType(
                    contentTypeDetector.detect(prefix, name),
                    command.contentType()
            );
            storagePort.store(storageKey, replayableContent, command.sizeBytes(), mimeType);
        } catch (IOException exception) {
            throw new UploadException(UploadError.FILE_READ_FAILED, exception);
        } catch (StoragePortException exception) {
            throw new UploadException(UploadError.STORAGE_UNAVAILABLE, exception);
        }
        deleteStoredObjectOnRollback(storageKey);

        Instant now = clock.now();
        var file = new FileEntity(
                fileId,
                userRepository.getReferenceById(command.userId()),
                name,
                mimeType,
                command.sizeBytes(),
                null,
                storageKey,
                false,
                now,
                now
        );
        fileRepository.saveAndFlush(file);

        if (folder != null) {
            fileFolderLinkRepository.saveAndFlush(new FileFolderLinkEntity(
                    new FileFolderLinkId(fileId, folder.getId()),
                    file,
                    folder,
                    now
            ));
        }
        eventPublisher.publishEvent(new FileUploadedEvent(fileId));

        operationLogService.recordSuccess(new OperationContext(
                command.userId(),
                "FILE_UPLOAD",
                "FILE",
                fileId,
                command.ipAddress()
        ));
        cacheInvalidator.evictAfterCommit(FolderService.cacheKey(
                command.userId(),
                command.parentFolderId()
        ));

        String parentPath = folder == null ? "" : folder.getFullPath();
        return FileItemResponse.from(file, command.parentFolderId(), parentPath);
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId) {
        var folder = folderRepository.findById(folderId)
                .orElseThrow(() -> new UploadException(UploadError.TARGET_FOLDER_NOT_FOUND));
        if (!folder.getOwner().getId().equals(userId)) {
            throw new UploadException(UploadError.ACCESS_DENIED);
        }
        if (folder.isDeleted()) {
            throw new UploadException(UploadError.TARGET_FOLDER_NOT_FOUND);
        }
        return folder;
    }

    private boolean hasNameConflict(UUID userId, FolderEntity parent, String name) {
        UUID parentId = parent == null ? null : parent.getId();
        return folderRepository.existsSiblingNamed(userId, parentId, name)
                || (parent == null
                ? fileRepository.existsAtRootWithName(userId, name)
                : fileRepository.existsInFolderWithName(userId, parentId, name));
    }

    private void deleteStoredObjectOnRollback(String storageKey) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    storagePort.delete(storageKey);
                }
            }
        });
    }

    private static String validateName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new UploadException(UploadError.NAME_EMPTY);
        }
        String basename = originalFilename.replace('\\', '/');
        int separator = basename.lastIndexOf('/');
        String name = basename.substring(separator + 1).strip();
        if (name.isBlank() || ".".equals(name) || "..".equals(name)) {
            throw new UploadException(UploadError.NAME_INVALID);
        }
        if (name.codePointCount(0, name.length()) > MAX_NAME_CODE_POINTS) {
            throw new UploadException(UploadError.NAME_TOO_LONG);
        }
        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw new UploadException(UploadError.NAME_INVALID);
        }
        return name;
    }

    private static String normalizeContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return DEFAULT_MIME_TYPE;
        }
        String normalized = contentType.strip();
        return normalized.length() > MAX_MIME_TYPE_LENGTH ? DEFAULT_MIME_TYPE : normalized;
    }

    private static String detectedContentType(String detectedType, String fallbackType) {
        if (detectedType == null
                || detectedType.isBlank()
                || DEFAULT_MIME_TYPE.equalsIgnoreCase(detectedType)) {
            return normalizeContentType(fallbackType);
        }
        return normalizeContentType(detectedType);
    }
}
