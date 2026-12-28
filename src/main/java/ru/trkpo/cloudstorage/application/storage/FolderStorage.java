package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.filesystem.FolderError;
import ru.trkpo.cloudstorage.application.filesystem.FolderException;
import ru.trkpo.cloudstorage.application.filesystem.FolderSizeCalculator;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class FolderStorage {

    private final FolderRepository folders;
    private final FileRepository files;

    public Optional<FolderEntity> find(UUID id) {
        return folders.findById(id);
    }

    public Optional<FolderEntity> findOwned(UUID id, UUID ownerId) {
        return folders.findByIdAndOwner_Id(id, ownerId);
    }

    public FolderEntity requireVisible(UUID folderId, UUID userId) {
        var folder = folders.findById(folderId)
                .orElseThrow(() -> new FolderException(FolderError.TARGET_FOLDER_NOT_FOUND));
        if (!folder.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }
        if (folder.isDeleted()) {
            throw new FolderException(FolderError.TARGET_FOLDER_NOT_FOUND);
        }
        return folder;
    }

    public boolean exists(UUID id) {
        return folders.existsById(id);
    }

    public List<FolderEntity> findAll(Collection<UUID> folderIds) {
        return folders.findAllById(folderIds);
    }

    public List<FolderEntity> children(UUID ownerId, UUID parentId) {
        return parentId == null
                ? folders.findByOwner_IdAndParentIsNullAndDeletedFalseOrderByNameAsc(ownerId)
                : folders.findByOwner_IdAndParent_IdAndDeletedFalseOrderByNameAsc(ownerId, parentId);
    }

    public List<FolderEntity> activeIn(UUID ownerId, UUID parentId) {
        return parentId == null
                ? folders.findActiveInRoot(ownerId)
                : folders.findActiveInFolder(ownerId, parentId);
    }

    public List<FolderEntity> search(UUID ownerId, String term) {
        return folders.findByOwner_IdAndDeletedFalseAndNameContainingIgnoreCaseOrderByNameAsc(ownerId, term);
    }

    public List<FolderEntity> descendants(UUID ownerId, String prefix) {
        return folders.findByOwner_IdAndFullPathStartingWith(ownerId, prefix);
    }

    public List<FolderEntity> subtreeFolders(Collection<UUID> ids) {
        return folders.findByIdIn(ids);
    }

    public List<UUID> activeSubtreeIds(UUID ownerId, UUID rootId) {
        return folders.findActiveSubtreeIds(ownerId, rootId);
    }

    public List<UUID> subtreeIds(UUID ownerId, UUID rootId) {
        return folders.findSubtreeIds(ownerId, rootId);
    }

    public boolean nameTaken(UUID ownerId, UUID parentId, String name) {
        return folders.existsSiblingNamed(ownerId, parentId, name) || fileExists(ownerId, parentId, name);
    }

    public boolean nameTakenByOther(UUID ownerId, UUID parentId, String name, UUID excludedId) {
        return folders.existsSiblingNamedExcludingFolder(ownerId, parentId, name, excludedId)
                || fileExists(ownerId, parentId, name);
    }

    private boolean fileExists(UUID ownerId, UUID parentId, String name) {
        return parentId == null ? files.existsAtRootWithName(ownerId, name)
                : files.existsInFolderWithName(ownerId, parentId, name);
    }

    public boolean folderExists(UUID ownerId, UUID parentId, String name) {
        return folders.existsSiblingNamed(ownerId, parentId, name);
    }

    public List<FolderEntity> conflicts(UUID ownerId, UUID parentId, String name, UUID excludedId) {
        return excludedId == null
                ? folders.findSiblingsNamed(ownerId, parentId, name)
                : folders.findSiblingsNamedExcludingFolder(ownerId, parentId, name, excludedId);
    }

    public long size(UUID userId, FolderEntity folder) {
        String path = folder.getFullPath();
        String prefix = path + "/";
        int length = prefix.codePointCount(0, prefix.length());

        List<FolderSizeCalculator.Node> nodes = new ArrayList<>();
        for (Object[] row : folders.findSubtreeNodes(userId, path, prefix, length)) {
            nodes.add(new FolderSizeCalculator.Node(
                    (UUID) row[0],
                    (UUID) row[1],
                    false
            ));
        }

        Map<UUID, Long> bytesByFolder = new HashMap<>();
        for (Object[] row : files.sumSizeByFolderInSubtree(userId, path, prefix, length)) {
            bytesByFolder.put(
                    (UUID) row[0],
                    ((Number) row[1]).longValue()
            );
        }
        return FolderSizeCalculator.totalSize(folder.getId(), nodes, bytesByFolder);
    }

    public void save(FolderEntity folder) {
        folders.saveAndFlush(folder);
    }

    public void saveAll(Collection<FolderEntity> items) {
        folders.saveAll(items);
    }

    public void saveSubtree(Collection<FolderEntity> items) {
        folders.saveAllAndFlush(items);
    }

    public void replacePathPrefix(UUID ownerId, String oldPrefix, String newPrefix) {
        int length = oldPrefix.codePointCount(0, oldPrefix.length());
        folders.replacePathPrefix(ownerId, oldPrefix, newPrefix, length, length + 1);
    }

    public int markDeleted(UUID ownerId, List<UUID> ids) {
        return folders.markDeleted(ownerId, ids);
    }

    public void detachDeletedChildren(Collection<UUID> ids) {
        folders.detachDeletedChildren(ids);
    }

    public void deletePermanently(Collection<UUID> ids) {
        folders.deleteAllByIdInBatch(ids);
    }
}
