package ru.trkpo.cloudstorage.web.auth;

import ru.trkpo.cloudstorage.application.auth.RegisteredUser;

import java.time.Instant;
import java.util.UUID;

public record RegistrationResponse(
        UUID id,
        String email,
        String displayName,
        long storageLimitBytes,
        Instant createdAt
) {

    public static RegistrationResponse from(RegisteredUser user) {
        return new RegistrationResponse(
                user.id(),
                user.email(),
                user.displayName(),
                user.storageLimitBytes(),
                user.createdAt()
        );
    }
}
