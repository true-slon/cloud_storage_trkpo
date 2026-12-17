package ru.trkpo.cloudstorage.application.auth;

import java.util.UUID;

public record AuthenticatedUser(UUID userId, UUID sessionId) {
}
