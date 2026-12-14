package ru.trkpo.cloudstorage.application.search;

import java.time.Instant;
import java.util.UUID;

public record SearchResultResponse(
        UUID id,
        SearchResultType type,
        String name,
        String fullPath,
        UUID parentFolderId,
        String mimeType,
        Long fileSizeBytes,
        Instant updatedAt
) {
}
