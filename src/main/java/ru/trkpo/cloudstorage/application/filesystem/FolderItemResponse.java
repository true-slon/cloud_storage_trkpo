package ru.trkpo.cloudstorage.application.filesystem;

import java.time.Instant;
import java.util.UUID;

public record FolderItemResponse(
        UUID id,
        String folderName,
        String fullPath,
        UUID parentFolderId,
        Instant createdAt,
        Instant updatedAt
) {
}
