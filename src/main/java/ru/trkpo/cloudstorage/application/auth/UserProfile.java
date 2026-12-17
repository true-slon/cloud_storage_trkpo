package ru.trkpo.cloudstorage.application.auth;

import java.time.Instant;
import java.util.UUID;

public record UserProfile(
        UUID id,
        String email,
        String displayName,
        long storageUsedBytes,
        long storageLimitBytes,
        Instant createdAt
) {
}
