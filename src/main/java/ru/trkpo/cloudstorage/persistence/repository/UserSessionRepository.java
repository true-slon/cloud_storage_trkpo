package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.trkpo.cloudstorage.persistence.entity.UserSessionEntity;

import java.util.Optional;
import java.util.UUID;

public interface UserSessionRepository extends JpaRepository<UserSessionEntity, UUID> {

    boolean existsByIdAndUser_IdAndRevokedAtIsNullAndExpiresAtAfter(
            UUID sessionId, UUID userId, java.time.Instant now
    );

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<UserSessionEntity> findByTokenHash(String tokenHash);
}
