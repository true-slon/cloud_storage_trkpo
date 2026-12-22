package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.SharedLinkEntity;

import java.util.Optional;
import java.util.UUID;

public interface SharedLinkRepository extends JpaRepository<SharedLinkEntity, UUID> {
    @Query("SELECT l.owner.id FROM SharedLinkEntity l WHERE l.tokenHash = :tokenHash")
    Optional<UUID> findOwnerIdByTokenHash(@Param("tokenHash") String tokenHash);

    Optional<SharedLinkEntity> findByTokenHash(String tokenHash);

    @Modifying
    @Query("DELETE FROM SharedLinkEntity l WHERE l.id = :id AND l.owner.id = :ownerId")
    int revoke(@Param("id") UUID id, @Param("ownerId") UUID ownerId);
}
