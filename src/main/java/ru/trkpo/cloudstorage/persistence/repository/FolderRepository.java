package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolderRepository extends JpaRepository<FolderEntity, UUID> {

    List<FolderEntity> findByOwner_IdAndParentIsNullAndDeletedFalseOrderByNameAsc(UUID ownerId);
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

    List<FolderEntity> findByOwner_IdAndParent_IdAndDeletedFalseOrderByNameAsc(
            UUID ownerId,
            UUID parentId
    );

    List<FolderEntity> findByOwner_IdAndDeletedFalseAndNameContainingIgnoreCaseOrderByNameAsc(
            UUID ownerId,
            String name
    );

    Optional<FolderEntity> findByIdAndOwner_Id(UUID id, UUID ownerId);

    List<FolderEntity> findByIdInAndOwner_IdAndDeletedFalse(List<UUID> ids, UUID ownerId);

    List<FolderEntity> findByIdIn(Collection<UUID> ids);

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE FolderEntity f SET f.parent = null
            WHERE f.deleted = true AND f.parent.id IN :deleting AND f.id NOT IN :deleting
            """)
    int detachDeletedChildren(@Param("deleting") Collection<UUID> deleting);

    @Query(value = """
            WITH RECURSIVE folder_tree(id) AS (
                SELECT id
                FROM folders
                WHERE id = :rootId
                  AND owner_user_id = :ownerId
                  AND is_deleted = FALSE
                UNION ALL
                SELECT child.id
                FROM folders child
                JOIN folder_tree parent ON child.parent_folder_id = parent.id
                WHERE child.owner_user_id = :ownerId
                  AND child.is_deleted = FALSE
            )
            SELECT id FROM folder_tree
            """, nativeQuery = true)
    List<UUID> findActiveSubtreeIds(
            @Param("ownerId") UUID ownerId,
            @Param("rootId") UUID rootId
    );

    @Query(value = """
            WITH RECURSIVE folder_tree(id) AS (
                SELECT id
                FROM folders
                WHERE id = :rootId
                  AND owner_user_id = :ownerId
                UNION ALL
                SELECT child.id
                FROM folders child
                JOIN folder_tree parent ON child.parent_folder_id = parent.id
                WHERE child.owner_user_id = :ownerId
            )
            SELECT id FROM folder_tree
            """, nativeQuery = true)
    List<UUID> findSubtreeIds(
            @Param("ownerId") UUID ownerId,
            @Param("rootId") UUID rootId
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("""
            UPDATE FolderEntity f
            SET f.deleted = true
            WHERE f.owner.id = :ownerId
              AND f.id IN :folderIds
              AND f.deleted = false
            """)
    int markDeleted(@Param("ownerId") UUID ownerId, @Param("folderIds") List<UUID> folderIds);

    List<FolderEntity> findByOwner_IdAndFullPathStartingWith(UUID ownerId, String fullPathPrefix);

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


    // Bulk updates bypass managed descendants. The next operation must reload their paths.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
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
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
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
              AND f.deleted = false
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND ((:parentId IS NULL AND f.parent IS NULL) OR f.parent.id = :parentId)
            """)
    boolean existsSiblingNamedExcludingFolder(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId,
            @Param("name") String name,
            @Param("excludedFolderId") UUID excludedFolderId
    );

    @Query("""
            SELECT f FROM FolderEntity f
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND ((:parentId IS NULL AND f.parent IS NULL) OR f.parent.id = :parentId)
            """)
    List<FolderEntity> findSiblingsNamed(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId,
            @Param("name") String name
    );

    @Query("""
            SELECT f FROM FolderEntity f
            WHERE f.owner.id = :ownerId
              AND f.id <> :excludedFolderId
              AND f.deleted = false
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND ((:parentId IS NULL AND f.parent IS NULL) OR f.parent.id = :parentId)
            """)
    List<FolderEntity> findSiblingsNamedExcludingFolder(
            @Param("ownerId") UUID ownerId,
            @Param("parentId") UUID parentId,
            @Param("name") String name,
            @Param("excludedFolderId") UUID excludedFolderId
    );
}
