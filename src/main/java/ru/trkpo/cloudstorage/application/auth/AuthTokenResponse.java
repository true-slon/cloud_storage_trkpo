package ru.trkpo.cloudstorage.application.auth;

import java.util.UUID;

public record AuthTokenResponse(
        String accessToken,
        String refreshToken,
        UUID sessionId,
        String tokenType,
        long expiresIn
) {
}
