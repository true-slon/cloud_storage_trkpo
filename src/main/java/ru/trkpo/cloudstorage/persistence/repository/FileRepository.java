package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

import java.util.List;
import java.util.UUID;

public interface FileRepository extends JpaRepository<FileEntity, UUID> {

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
