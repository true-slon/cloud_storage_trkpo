package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolderRepository extends JpaRepository<FolderEntity, UUID> {

    List<FolderEntity> findByOwner_IdAndParentIsNullOrderByNameAsc(UUID ownerId);

    List<FolderEntity> findByOwner_IdAndParent_IdOrderByNameAsc(UUID ownerId, UUID parentId);

    Optional<FolderEntity> findByIdAndOwner_Id(UUID id, UUID ownerId);

    List<FolderEntity> findByOwner_IdAndFullPathStartingWith(UUID ownerId, String fullPathPrefix);

    @Query("""
            SELECT CASE WHEN COUNT(f) > 0 THEN true ELSE false END
            FROM FolderEntity f
            WHERE f.owner.id = :ownerId
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND ((:parentId IS NULL AND f.parent IS NULL) OR f.parent.id = :parentId)
            """)
    boolean existsSiblingNamed(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId,
            @Param("name") String name
    );

    @Query("""
            SELECT CASE WHEN COUNT(f) > 0 THEN true ELSE false END
            FROM FolderEntity f
            WHERE f.owner.id = :ownerId
              AND f.id <> :excludedFolderId
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND ((:parentId IS NULL AND f.parent IS NULL) OR f.parent.id = :parentId)
            """)
    boolean existsSiblingNamedExcludingFolder(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId,
            @Param("name") String name,
            @Param("excludedFolderId") UUID excludedFolderId
    );
}
