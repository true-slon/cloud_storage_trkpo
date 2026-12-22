package ru.trkpo.cloudstorage.application.filesystem;

import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

import java.time.Instant;
import java.util.UUID;

public record FileItemResponse(
        UUID id,
        String fileName,
        String fileExtension,
        String mimeType,
        String nameMimeType,
        long fileSizeBytes,
        String category,
        String previewStatus,
        UUID parentFolderId,
        String fullPath,
        Instant createdAt,
        Instant updatedAt
) {

    private static final FileTypeDetector NAME_TYPE_DETECTOR = new FileTypeDetector();

    public static FileItemResponse from(FileEntity file, UUID parentFolderId, String parentPath) {
        String fullName = file.getName();
        int extensionSeparator = fullName.lastIndexOf('.');
        String fileName = extensionSeparator > 0 && extensionSeparator < fullName.length() - 1
                ? fullName.substring(0, extensionSeparator)
                : fullName;
        String fileExtension = extensionSeparator > 0 && extensionSeparator < fullName.length() - 1
                ? fullName.substring(extensionSeparator + 1)
                : "";
        return new FileItemResponse(
                file.getId(),
                fileName,
                fileExtension,
                file.getMimeType(),
                NAME_TYPE_DETECTOR.detectByName(fullName),
                file.getSizeBytes(),
                categoryFor(file.getMimeType()),
                file.getPreviewStatus().name(),
                parentFolderId,
                appendPath(parentPath, fullName),
                file.getCreatedAt(),
                file.getUpdatedAt()
        );
    }

    private static String categoryFor(String mimeType) {
        FileCategory category = FileCategory.fromMimeType(mimeType);
        return category == null ? null : category.name();
    }

    private static String appendPath(String parentPath, String name) {
        return parentPath == null || parentPath.isBlank()
                ? "/" + name
                : parentPath + "/" + name;
    }
}
