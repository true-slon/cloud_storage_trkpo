package ru.trkpo.cloudstorage.application.filesystem;

import java.time.Instant;
import java.util.UUID;

public final class RenameDTOs {

    private RenameDTOs() {
    }

    public record RenameRequest(String name) {
    }

    public record RenamedFileResponse(
            UUID id,
            String fileName,
            String fileExtension,
            String mimeType,
            long fileSizeBytes,
            UUID parentFolderId,
            String fullPath,
            FileCategory category,
            Instant createdAt,
            Instant updatedAt
    ) {
    }
}
