package ru.trkpo.cloudstorage.application.search;

import ru.trkpo.cloudstorage.application.filesystem.FileCategory;

import java.time.Instant;
import java.util.UUID;

public record SearchResultResponse(
        UUID id,
        SearchResultType type,
        FileCategory category,
        String name,
        String fullPath,
        UUID parentFolderId,
        String mimeType,
        Long fileSizeBytes,
        Instant updatedAt
) {
}
