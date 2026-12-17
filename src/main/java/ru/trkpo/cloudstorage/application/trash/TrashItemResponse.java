package ru.trkpo.cloudstorage.application.trash;

import java.time.Instant;
import java.util.UUID;

public record TrashItemResponse(
        UUID trashEntryId,
        String objectType,
        UUID objectId,
        String name,
        String originalPath,
        long sizeBytes,
        Instant deletedAt,
        long daysUntilAutoDelete
) {
}
