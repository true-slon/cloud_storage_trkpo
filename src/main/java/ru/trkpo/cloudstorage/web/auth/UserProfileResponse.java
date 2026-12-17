package ru.trkpo.cloudstorage.web.auth;

import ru.trkpo.cloudstorage.application.auth.UserProfile;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String email,
        String displayName,
        long storageUsedBytes,
        long storageLimitBytes,
        Instant createdAt
) {

    public static UserProfileResponse from(UserProfile profile) {
        return new UserProfileResponse(
                profile.id(),
                profile.email(),
                profile.displayName(),
                profile.storageUsedBytes(),
                profile.storageLimitBytes(),
                profile.createdAt()
        );
    }
}
