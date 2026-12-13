package ru.trkpo.cloudstorage.application.filesystem;

import java.io.InputStream;
import java.util.UUID;

public record UploadFileCommand(
        UUID userId,
        UUID parentFolderId,
        String originalFilename,
        String contentType,
        long sizeBytes,
        InputStream content,
        String ipAddress
) {
}
