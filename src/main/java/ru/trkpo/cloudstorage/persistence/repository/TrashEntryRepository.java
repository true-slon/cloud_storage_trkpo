package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;

import java.util.List;
import java.util.UUID;

public interface TrashEntryRepository extends JpaRepository<TrashEntryEntity, UUID> {

    @Query("""
            SELECT t.folder.fullPath
            FROM TrashEntryEntity t
            WHERE t.owner.id = :ownerId
              AND t.folder IS NOT NULL
            """)
    List<String> findTrashedFolderPathsByOwnerId(@Param("ownerId") UUID ownerId);

    @Query("""
            SELECT t.file.id
            FROM TrashEntryEntity t
            WHERE t.owner.id = :ownerId
              AND t.file IS NOT NULL
            """)
    List<UUID> findTrashedFileIdsByOwnerId(@Param("ownerId") UUID ownerId);
}
