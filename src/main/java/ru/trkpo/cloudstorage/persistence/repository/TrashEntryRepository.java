package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;

import java.util.List;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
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
    @EntityGraph(attributePaths = {"file", "folder"})
    List<TrashEntryEntity> findByOwner_IdOrderByDeletedAtDesc(UUID ownerId);

    @EntityGraph(attributePaths = "owner")
    List<TrashEntryEntity> findByAutoDeleteAtLessThanEqualOrderByAutoDeleteAtAsc(Instant currentTime);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT entry FROM TrashEntryEntity entry
            WHERE entry.id = :id AND entry.owner.id = :ownerId
            """)
    Optional<TrashEntryEntity> lockByIdAndOwnerId(
            @Param("id") UUID id,
            @Param("ownerId") UUID ownerId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT entry FROM TrashEntryEntity entry
            WHERE entry.id IN :ids AND entry.owner.id = :ownerId
            ORDER BY entry.id
            """)
    List<TrashEntryEntity> lockByIdInAndOwnerId(
            @Param("ids") Collection<UUID> ids,
            @Param("ownerId") UUID ownerId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT entry FROM TrashEntryEntity entry
            WHERE entry.owner.id = :ownerId
            ORDER BY entry.id
            """)
    List<TrashEntryEntity> lockAllByOwnerId(@Param("ownerId") UUID ownerId);

    List<TrashEntryEntity> findByFolder_IdIn(Collection<UUID> folderIds);

    List<TrashEntryEntity> findByFile_IdIn(Collection<UUID> fileIds);

    boolean existsByFolder_Id(UUID folderId);

    boolean existsByFile_Id(UUID fileId);
}
