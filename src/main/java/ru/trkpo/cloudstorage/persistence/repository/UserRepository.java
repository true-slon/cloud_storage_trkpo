package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {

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
