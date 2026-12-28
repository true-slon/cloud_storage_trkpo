package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.persistence.entity.UserSessionEntity;
import ru.trkpo.cloudstorage.persistence.repository.UserSessionRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class SessionStorage {

    private final UserSessionRepository sessions;

    public boolean isActive(UUID sessionId, UUID userId, Instant now) {
        return sessions.existsByIdAndUser_IdAndRevokedAtIsNullAndExpiresAtAfter(sessionId, userId, now);
    }

    public Optional<UserSessionEntity> lockByTokenHash(String tokenHash) {
        return sessions.findByTokenHash(tokenHash);
    }

    public void save(UserSessionEntity session) {
        sessions.saveAndFlush(session);
    }
}
