package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;

import java.util.List;
import java.util.UUID;

public interface FileFolderLinkRepository extends JpaRepository<FileFolderLinkEntity, FileFolderLinkId> {

    @EntityGraph(attributePaths = "folder")
    List<FileFolderLinkEntity> findByFile_IdIn(List<UUID> fileIds);
    List<FileFolderLinkEntity> findByFile_Id(UUID fileId);

    @Query("""
            SELECT DISTINCT link.file
            FROM FileFolderLinkEntity link
            WHERE link.folder.id IN :folderIds
              AND link.file.owner.id = :ownerId
              AND link.file.deleted = false
            """)
    List<FileEntity> findActiveFilesInFolders(
            @Param("ownerId") UUID ownerId,
            @Param("folderIds") List<UUID> folderIds
    );

    @Query("""
            SELECT DISTINCT link.file
            FROM FileFolderLinkEntity link
            WHERE link.folder.id IN :folderIds
              AND link.file.owner.id = :ownerId
            """)
    List<FileEntity> findFilesInFolders(
            @Param("ownerId") UUID ownerId,
            @Param("folderIds") List<UUID> folderIds
    );

    void deleteByFile_Id(UUID fileId);
}
