package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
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
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM FileEntity f WHERE f.id IN :fileIds ORDER BY f.id")
    List<FileEntity> findByIdIn(@Param("fileIds") Collection<UUID> fileIds);

    @Modifying
    @Transactional
    @Query("""
            UPDATE FileEntity f
            SET f.previewStatus = :status, f.previewStorageKey = :storageKey
            WHERE f.id = :fileId
            """)
    int updatePreviewStatus(
            @Param("fileId") UUID fileId,
            @Param("status") FilePreviewStatus status,
            @Param("storageKey") String storageKey
    );

    Optional<FileEntity> findByIdAndOwner_IdAndDeletedFalse(UUID fileId, UUID ownerId);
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
}
