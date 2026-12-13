package ru.trkpo.cloudstorage.application.filesystem;

import java.util.UUID;

public record UploadFileCommand(
        UUID userId,
        UUID parentFolderId,
        String originalFilename,
        String contentType,
        long sizeBytes,
        UploadContentSource content,
        String ipAddress
) {
}
