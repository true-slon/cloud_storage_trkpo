package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class FileStorage {

    private final FileRepository files;
    private final FileFolderLinkRepository links;

    public Optional<FileEntity> find(UUID id) {
        return files.findById(id);
    }

    public Optional<FileEntity> lockOwned(UUID id, UUID ownerId) {
        return files.findByIdAndOwner_Id(id, ownerId);
    }

    public Optional<FileEntity> findActive(UUID id, UUID ownerId) {
        return files.findByIdAndOwner_IdAndDeletedFalse(id, ownerId);
    }

    public Optional<FileEntity> lockForPreview(UUID id, UUID ownerId) {
        return files.findForPreviewByIdAndOwner_IdAndDeletedFalse(id, ownerId);
    }

    public List<FileEntity> lockByIds(Collection<UUID> ids) {
        return files.findByIdIn(ids);
    }

    public boolean exists(UUID id) {
        return files.existsById(id);
    }

    public List<FileEntity> activeIn(UUID ownerId, UUID folderId) {
        return folderId == null ? files.findActiveInRoot(ownerId) : files.findActiveInFolder(ownerId, folderId);
    }

    public List<FileEntity> visibleIn(UUID ownerId, UUID folderId) {
        return files.findVisibleInFolder(ownerId, folderId);
    }

    public List<FileEntity> search(UUID ownerId, String term) {
        return files.findByOwner_IdAndDeletedFalseAndNameContainingIgnoreCaseOrderByNameAsc(ownerId, term);
    }

    public boolean nameTakenByOther(UUID ownerId, UUID folderId, String name, UUID excludedId) {
        return folderId == null
                ? !files.findRootConflicts(ownerId, name, excludedId).isEmpty()
                : files.existsInFolderWithNameExcludingFile(ownerId, folderId, name, excludedId);
    }

    public List<UUID> conflictIds(UUID ownerId, UUID folderId, String name, UUID excludedId) {
        if (folderId == null) {
            return files.findRootConflicts(ownerId, name, excludedId);
        }
        return excludedId == null
                ? files.findIdsInFolderWithName(ownerId, folderId, name)
                : files.findIdsInFolderWithNameExcludingFile(ownerId, folderId, name, excludedId);
    }

    public List<FileFolderLinkEntity> locations(UUID fileId) {
        return links.findByFile_Id(fileId);
    }

    public List<FileFolderLinkEntity> locationsFor(List<UUID> fileIds) {
        return links.findByFile_IdIn(fileIds);
    }

    public List<FileEntity> activeInFolders(UUID ownerId, List<UUID> folderIds) {
        return links.findActiveFilesInFolders(ownerId, folderIds);
    }

    public List<FileEntity> allInFolders(UUID ownerId, List<UUID> folderIds) {
        return links.findFilesInFolders(ownerId, folderIds);
    }

    public FileEntity save(FileEntity file) {
        return files.saveAndFlush(file);
    }

    public void saveAll(Collection<FileEntity> items) {
        files.saveAll(items);
    }

    public void link(FileFolderLinkEntity link) {
        links.saveAndFlush(link);
    }

    public void unlink(Collection<FileFolderLinkEntity> removed) {
        links.deleteAll(removed);
        links.flush();
    }

    public void unlinkAll(UUID fileId) {
        links.deleteByFile_Id(fileId);
    }

    public int updatePreviewStatus(UUID id, String sourceKey, FilePreviewStatus status, String previewKey) {
        return files.updatePreviewStatus(id, sourceKey, status, previewKey);
    }

    public int markDeleted(UUID ownerId, Collection<UUID> ids) {
        return files.markDeleted(ownerId, ids);
    }

    public void deletePermanently(Collection<UUID> ids) {
        files.deleteAllByIdInBatch(ids);
    }
}
