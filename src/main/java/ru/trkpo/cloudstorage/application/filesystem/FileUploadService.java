package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.ContentTypeDetector;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.preview.FileUploadedEvent;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.application.trash.StorageCleanupQueue;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.io.IOException;
import java.io.PushbackInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileUploadService {

    public static final long MAX_FILE_SIZE_BYTES = 4L * 1024 * 1024 * 1024;
    private static final int MAX_NAME_CODE_POINTS = 255;
    private static final int MAX_MIME_TYPE_LENGTH = 255;
    private static final int CONTENT_TYPE_PREFIX_BYTES = 8192;
    private static final String DEFAULT_MIME_TYPE = "application/octet-stream";

    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final UserStorage userStorage;
    private final StoragePort storagePort;
    private final QuotaService quotaService;
    private final FolderListingStorage listings;
    private final ContentTypeDetector contentTypeDetector;
    private final ApplicationEventPublisher eventPublisher;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;
    private final CopyNameGenerator copyNameGenerator;
    private final StorageCleanupQueue storageCleanupQueue;
    private final StorageRollbackCleanup rollbackCleanup;

    @Transactional
    public FileItemResponse upload(UploadFileCommand command) {
        return uploadBatch(List.of(command), null).getFirst();
    }

    @Transactional
    public List<FileItemResponse> uploadBatch(List<UploadFileCommand> commands, List<UploadResolution> resolutions) {
        if (commands == null || commands.isEmpty()) {
            throw new UploadException(UploadError.NO_FILES);
        }
        if (resolutions != null && resolutions.size() != commands.size()) {
            throw new UploadException(UploadError.INVALID_BATCH);
        }

        UUID userId = commands.getFirst().userId();
        UUID parentId = commands.getFirst().parentFolderId();
        userStorage.lockOwner(userId);
        FolderEntity folder = parentId == null ? null : requireOwnedFolder(parentId, userId);
        List<PlannedUpload> uploads = planUploads(commands, resolutions, userId, parentId);
        // Admission uses the selected bytes (F_Upl_8–9). Accounting uses the actual delta.
        try {
            quotaService.ensureAvailable(userId, uploads.stream().mapToLong(u -> u.command().sizeBytes()).sum());
        } catch (StorageQuotaExceededException exception) {
            throw new UploadException(UploadError.STORAGE_QUOTA_EXCEEDED, exception);
        }
        adjustQuota(userId, uploads);

        return uploads.stream().map(upload -> storeUpload(upload, folder)).toList();
    }

    private List<PlannedUpload> planUploads(
            List<UploadFileCommand> commands,
            List<UploadResolution> resolutions,
            UUID userId,
            UUID parentId
    ) {
        Set<String> reservedNames = new HashSet<>();
        List<PlannedUpload> uploads = new ArrayList<>();
        for (int index = 0; index < commands.size(); index++) {
            UploadFileCommand command = commands.get(index);
            UploadResolution resolution = resolutions == null ? UploadResolution.CREATE : resolutions.get(index);
            if (!Objects.equals(userId, command.userId()) || !Objects.equals(parentId, command.parentFolderId())
                    || resolution == null || resolution.action() == null) {
                throw new UploadException(UploadError.INVALID_BATCH);
            }
            if (command.sizeBytes() < 0 || command.sizeBytes() > MAX_FILE_SIZE_BYTES) {
                throw new UploadException(UploadError.FILE_TOO_LARGE);
            }

            String name = validateName(command.originalFilename());
            FileEntity replacement = null;
            if (resolution.action() != UploadResolution.Action.COPY) {
                if (!reservedNames.add(NameValidator.comparisonKey(name))) {
                    throw new UploadException(UploadError.NAME_CONFLICT);
                }
                if (resolution.action() == UploadResolution.Action.REPLACE) {
                    replacement = requireReplacement(userId, parentId, name, resolution.replaceFileId());
                    name = replacement.getName();
                } else if (folderStorage.nameTaken(userId, parentId, name)) {
                    throw new UploadException(UploadError.NAME_CONFLICT);
                }
            }
            uploads.add(new PlannedUpload(command, name, replacement, resolution.action()));
        }

        // Reserve explicitly chosen names before assigning suffixes to copies.
        return uploads.stream().map(upload -> {
            if (upload.action() != UploadResolution.Action.COPY) {
                return upload;
            }
            String name;
            try {
                name = copyNameGenerator.uniqueFileName(upload.name(), candidate ->
                        reservedNames.contains(NameValidator.comparisonKey(candidate))
                                || folderStorage.nameTaken(userId, parentId, candidate)
                );
            } catch (IllegalArgumentException exception) {
                throw new UploadException(UploadError.NAME_TOO_LONG, exception);
            }
            reservedNames.add(NameValidator.comparisonKey(name));
            return new PlannedUpload(upload.command(), name, null, upload.action());
        }).toList();
    }

    private FileEntity requireReplacement(UUID userId, UUID parentId, String name, UUID expectedId) {
        var matches = fileStorage.conflictIds(userId, parentId, name, null);
        if (matches.size() != 1 || !matches.getFirst().equals(expectedId)
                || folderStorage.folderExists(userId, parentId, name)) {
            throw new UploadException(UploadError.NAME_CONFLICT);
        }
        return fileStorage.lockOwned(expectedId, userId)
                .orElseThrow(() -> new UploadException(UploadError.NAME_CONFLICT));
    }

    private void adjustQuota(UUID userId, List<PlannedUpload> uploads) {
        try {
            long delta = uploads.stream().mapToLong(PlannedUpload::quotaDelta).reduce(0L, Math::addExact);
            if (delta < 0) {
                quotaService.releaseUsedBytes(userId, -delta);
            } else {
                quotaService.addUsedBytes(userId, delta);
            }
        } catch (StorageQuotaExceededException | ArithmeticException exception) {
            throw new UploadException(UploadError.STORAGE_QUOTA_EXCEEDED, exception);
        }
    }

    private FileItemResponse storeUpload(PlannedUpload upload, FolderEntity folder) {
        UploadFileCommand command = upload.command();
        FileEntity file = upload.replacement();
        UUID fileId = file == null ? idGenerator.nextId() : file.getId();
        String storageKey = "files/" + fileId + (file == null ? "" : "-" + idGenerator.nextId());
        String mimeType = storeContent(command, upload.name(), storageKey);
        Instant now = clock.now();

        if (file == null) {
            file = new FileEntity(
                    fileId, userStorage.reference(command.userId()), upload.name(), mimeType,
                    command.sizeBytes(), null, storageKey, false, now, now
            );
            fileStorage.save(file);
            if (folder != null) {
                fileStorage.link(new FileFolderLinkEntity(
                        new FileFolderLinkId(fileId, folder.getId()), file, folder, now
                ));
            }
        } else {
            storageCleanupQueue.enqueueFileContent(file);
            file.replaceContent(mimeType, command.sizeBytes(), storageKey, now);
            file = fileStorage.save(file);
            fileStorage.locations(fileId).forEach(link ->
                    listings.invalidate(command.userId(), link.getFolder().getId())
            );
        }

        eventPublisher.publishEvent(new FileUploadedEvent(fileId, storageKey));
        operationLogService.recordSuccess(new OperationContext(
                command.userId(), "FILE_UPLOAD", "FILE", fileId, command.ipAddress()
        ));
        listings.invalidate(command.userId(), command.parentFolderId());

        String parentPath = folder == null ? "" : folder.getFullPath();
        return FileItemResponse.from(file, command.parentFolderId(), parentPath);
    }

    private String storeContent(UploadFileCommand command, String name, String storageKey) {
        try (var content = command.content().open()) {
            var replayableContent = new PushbackInputStream(content, CONTENT_TYPE_PREFIX_BYTES);
            byte[] prefix = replayableContent.readNBytes(CONTENT_TYPE_PREFIX_BYTES);
            replayableContent.unread(prefix);
            String mimeType = detectedContentType(
                    contentTypeDetector.detect(prefix, name),
                    command.contentType()
            );
            rollbackCleanup.trackNewObject(storageKey);
            storagePort.store(storageKey, replayableContent, command.sizeBytes(), mimeType);
            return mimeType;
        } catch (IOException exception) {
            throw new UploadException(UploadError.FILE_READ_FAILED, exception);
        } catch (StoragePortException exception) {
            throw new UploadException(UploadError.STORAGE_UNAVAILABLE, exception);
        }
    }

    private record PlannedUpload(
            UploadFileCommand command, String name, FileEntity replacement, UploadResolution.Action action
    ) {
        long quotaDelta() {
            return command.sizeBytes() - (replacement == null ? 0 : replacement.getSizeBytes());
        }
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId) {
        var folder = folderStorage.find(folderId)
                .orElseThrow(() -> new UploadException(UploadError.TARGET_FOLDER_NOT_FOUND));
        if (!folder.getOwner().getId().equals(userId)) {
            throw new UploadException(UploadError.ACCESS_DENIED);
        }
        if (folder.isDeleted()) {
            throw new UploadException(UploadError.TARGET_FOLDER_NOT_FOUND);
        }
        return folder;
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
