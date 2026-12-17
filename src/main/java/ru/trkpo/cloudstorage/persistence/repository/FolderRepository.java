package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolderRepository extends JpaRepository<FolderEntity, UUID> {

    @Query("""
            SELECT f FROM FolderEntity f
            WHERE f.owner.id = :ownerId AND f.deleted = false
              AND f.parent.id = :parentId
            """)
    List<FolderEntity> findActiveInFolder(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId
    );

    @Query("""
            SELECT f FROM FolderEntity f
            WHERE f.owner.id = :ownerId AND f.deleted = false
              AND f.parent IS NULL
            """)
    List<FolderEntity> findActiveInRoot(@Param("ownerId") UUID ownerId);

    List<FolderEntity> findByOwner_IdAndParentIsNullOrderByNameAsc(UUID ownerId);

    List<FolderEntity> findByOwner_IdAndParent_IdOrderByNameAsc(UUID ownerId, UUID parentId);

    Optional<FolderEntity> findByIdAndOwner_Id(UUID id, UUID ownerId);

    @Query("""
            SELECT f.id, f.parent.id
            FROM FolderEntity f
            WHERE f.owner.id = :ownerId AND f.deleted = false
              AND (f.fullPath = :path
                   OR SUBSTRING(f.fullPath, 1, :length) = :prefix)
            """)
    List<Object[]> findSubtreeNodes(
            @Param("ownerId") UUID ownerId,
            @Param("path") String path,
            @Param("prefix") String prefix,
            @Param("length") int length
    );

    List<FolderEntity> findByOwner_IdAndFullPathStartingWith(UUID ownerId, String prefix);

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE FolderEntity f
            SET f.fullPath = CONCAT(:newPrefix, SUBSTRING(f.fullPath, :cut))
            WHERE f.owner.id = :ownerId AND f.deleted = false
              AND SUBSTRING(f.fullPath, 1, :length) = :oldPrefix
            """)
    int replacePathPrefix(
            @Param("ownerId") UUID ownerId,
            @Param("oldPrefix") String oldPrefix,
            @Param("newPrefix") String newPrefix,
            @Param("length") int length,
            @Param("cut") int cut
    );

    @Query("""
            SELECT CASE WHEN COUNT(f) > 0 THEN true ELSE false END
            FROM FolderEntity f
            WHERE f.owner.id = :ownerId AND f.deleted = false
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND ((:parentId IS NULL AND f.parent IS NULL) OR f.parent.id = :parentId)
            """)
    boolean existsSiblingNamed(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId,
            @Param("name") String name
    );
}
