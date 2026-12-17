package ru.trkpo.cloudstorage.application.filesystem;

import java.time.Instant;
import java.util.UUID;

public final class PropertiesDTOs {

    private PropertiesDTOs() {
    }

    public record ObjectProperties(
            ObjectType type,
            UUID id,
            String name,
            String extension,
            String mimeType,
            FileCategory category,
            long sizeBytes,
            Instant createdAt,
            Instant updatedAt,
            String fullPath
    ) {
    }
}
