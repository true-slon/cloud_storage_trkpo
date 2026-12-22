package ru.trkpo.cloudstorage.persistence.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileRepository extends JpaRepository<FileEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<FileEntity> findByIdAndOwner_Id(UUID id, UUID ownerId);

    @Query("""
            SELECT f FROM FileEntity f
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
              AND EXISTS (
                    SELECT l.id FROM FileFolderLinkEntity l
                    WHERE l.file.id = f.id AND l.folder.id = :folderId
              )
            """)
    List<FileEntity> findActiveInFolder(
            @Param("ownerId") UUID ownerId,
            @Param("folderId") UUID folderId
    );

    @Query("""
            SELECT f FROM FileEntity f
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
              AND NOT EXISTS (
                    SELECT l.id FROM FileFolderLinkEntity l WHERE l.file.id = f.id
              )
            """)
    List<FileEntity> findActiveInRoot(@Param("ownerId") UUID ownerId);

    @Query("""
            SELECT f FROM FileEntity f
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
              AND (
                    (:folderId IS NULL AND NOT EXISTS (
                        SELECT l.id FROM FileFolderLinkEntity l WHERE l.file.id = f.id
                    ))
                    OR
                    (:folderId IS NOT NULL AND EXISTS (
                        SELECT l.id FROM FileFolderLinkEntity l
                        WHERE l.file.id = f.id AND l.folder.id = :folderId
                    ))
              )
            ORDER BY LOWER(f.name), f.id
            """)
    List<FileEntity> findVisibleInFolder(
            @Param("ownerId") UUID ownerId,
            @Param("folderId") UUID folderId
    );

    List<FileEntity> findByOwner_IdAndDeletedFalseAndNameContainingIgnoreCaseOrderByNameAsc(
            UUID ownerId,
            String name
    );
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM FileEntity f WHERE f.id IN :fileIds ORDER BY f.id")
    List<FileEntity> findByIdIn(@Param("fileIds") Collection<UUID> fileIds);

    @Modifying
    @Transactional
    @Query("""
            UPDATE FileEntity f
            SET f.previewStatus = :status, f.previewStorageKey = :storageKey
            WHERE f.id = :fileId AND f.storageObjectKey = :sourceKey
              AND (f.previewStatus <> ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus.READY
                   OR :storageKey IS NOT NULL)
            """)
    int updatePreviewStatus(
            @Param("fileId") UUID fileId,
            @Param("sourceKey") String sourceKey,
            @Param("status") FilePreviewStatus status,
            @Param("storageKey") String storageKey
    );

    Optional<FileEntity> findByIdAndOwner_IdAndDeletedFalse(UUID fileId, UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<FileEntity> findForPreviewByIdAndOwner_IdAndDeletedFalse(UUID fileId, UUID ownerId);

    // A later move in the same batch must see the rows just sent to trash.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE FileEntity f
            SET f.deleted = true
            WHERE f.owner.id = :ownerId
              AND f.id IN :fileIds
              AND f.deleted = false
            """)
    int markDeleted(@Param("ownerId") UUID ownerId, @Param("fileIds") Collection<UUID> fileIds);

    @Query("""
            SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END
            FROM FileFolderLinkEntity l
            WHERE l.folder.id = :folderId
              AND l.file.owner.id = :ownerId
              AND l.file.deleted = false
              AND LOWER(TRIM(l.file.name)) = LOWER(:name)
            """)
    boolean existsInFolderWithName(
            @Param("ownerId") UUID ownerId,
            @Param("folderId") UUID folderId,
            @Param("name") String name
    );

    @Query("""
            SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END
            FROM FileFolderLinkEntity l
            WHERE l.folder.id = :folderId
              AND l.file.owner.id = :ownerId
              AND l.file.deleted = false
              AND l.file.id <> :excludedFileId
              AND LOWER(TRIM(l.file.name)) = LOWER(:name)
            """)
    boolean existsInFolderWithNameExcludingFile(
            @Param("ownerId") UUID ownerId,
            @Param("folderId") UUID folderId,
            @Param("name") String name,
            @Param("excludedFileId") UUID excludedFileId
    );

    @Query("""
            SELECT l.file.id
            FROM FileFolderLinkEntity l
            WHERE l.folder.id = :folderId
              AND l.file.owner.id = :ownerId
              AND l.file.deleted = false
              AND LOWER(TRIM(l.file.name)) = LOWER(:name)
            """)
    List<UUID> findIdsInFolderWithName(
            @Param("ownerId") UUID ownerId,
            @Param("folderId") UUID folderId,
            @Param("name") String name
    );

    @Query("""
            SELECT l.file.id
            FROM FileFolderLinkEntity l
            WHERE l.folder.id = :folderId
              AND l.file.owner.id = :ownerId
              AND l.file.deleted = false
              AND l.file.id <> :excludedFileId
              AND LOWER(TRIM(l.file.name)) = LOWER(:name)
            """)
    List<UUID> findIdsInFolderWithNameExcludingFile(
            @Param("ownerId") UUID ownerId,
            @Param("folderId") UUID folderId,
            @Param("name") String name,
            @Param("excludedFileId") UUID excludedFileId
    );

    @Query("""
            SELECT CASE WHEN COUNT(f) > 0 THEN true ELSE false END
            FROM FileEntity f
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND NOT EXISTS (
                    SELECT l.id FROM FileFolderLinkEntity l WHERE l.file.id = f.id
              )
            """)
    boolean existsAtRootWithName(@Param("ownerId") UUID ownerId, @Param("name") String name);

    @Query("""
            SELECT f.id FROM FileEntity f
            WHERE f.owner.id = :ownerId AND f.deleted = false
              AND (:excluded IS NULL OR f.id <> :excluded)
              AND LOWER(TRIM(f.name)) = LOWER(:name)
              AND NOT EXISTS (SELECT l.id FROM FileFolderLinkEntity l WHERE l.file.id = f.id)
            """)
    List<UUID> findRootConflicts(@Param("ownerId") UUID ownerId, @Param("name") String name,
                                 @Param("excluded") UUID excluded);
     @Query("""
            SELECT l.folder.id, SUM(f.sizeBytes)
            FROM FileFolderLinkEntity l
            JOIN l.file f
            WHERE f.owner.id = :ownerId
              AND f.deleted = false
              AND (l.folder.fullPath = :path
                   OR SUBSTRING(l.folder.fullPath, 1, :length) = :prefix)
            GROUP BY l.folder.id
            """)
    List<Object[]> sumSizeByFolderInSubtree(
            @Param("ownerId") UUID ownerId,
            @Param("path") String path,
            @Param("prefix") String prefix,
            @Param("length") int length
    );
}
