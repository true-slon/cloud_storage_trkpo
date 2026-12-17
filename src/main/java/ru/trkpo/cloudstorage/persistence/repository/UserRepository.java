package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    // Serialize writes without blocking foreign-key checks from the audit transaction.
    @Query(value = "SELECT id FROM dat_users WHERE id = :userId FOR NO KEY UPDATE", nativeQuery = true)
    Optional<UUID> lockOwner(@Param("userId") UUID userId);

    boolean existsByEmailIgnoreCase(String email);

    Optional<UserEntity> findByEmailIgnoreCase(String email);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntity u
            SET u.storageUsedBytes = u.storageUsedBytes + :bytes
            WHERE u.id = :userId
              AND u.storageUsedBytes <= u.storageLimitBytes - :bytes
            """)
    int addUsedBytesWithinLimit(@Param("userId") UUID userId, @Param("bytes") long bytes);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntity u
            SET u.storageUsedBytes = u.storageUsedBytes - :bytes
            WHERE u.id = :userId
              AND u.storageUsedBytes >= :bytes
            """)
    int releaseUsedBytes(@Param("userId") UUID userId, @Param("bytes") long bytes);
}
