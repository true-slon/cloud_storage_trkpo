package ru.trkpo.cloudstorage.application.trash;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.CopyNameGenerator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TrashRecoveryService {

    private static final CopyNameGenerator COPY_NAMES = new CopyNameGenerator();
    private static final String ROOT_FALLBACK_NOTIFICATION =
            "Исходная папка недоступна, объект восстановлен в корневую папку";

    private final UserStorage userStorage;
    private final TrashStorage trashStorage;
    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final ClockPort clock;
    private final FolderListingStorage listings;
    private final OperationLogService operationLogService;

    @Transactional
    public List<TrashItemResponse> list(UUID userId, String ipAddress) {
        var now = clock.now();
        List<TrashItemResponse> items = trashStorage.list(userId).stream()
                .map(entry -> toResponse(entry, now))
                .toList();
        operationLogService.recordSuccess(new OperationContext(
                userId,
                "TRASH_LIST",
                "TRASH",
                null,
                ipAddress
        ));
        return items;
    }

    @Transactional
    public TrashRestoreResponse restore(UUID userId, UUID trashEntryId, String ipAddress) {
        userStorage.lockOwner(userId);
        TrashEntryEntity entry = trashStorage.lock(trashEntryId, userId)
                .orElseThrow(() -> new TrashException(TrashError.TRASH_ENTRY_NOT_FOUND));
        var now = clock.now();
        if (!now.isBefore(entry.getAutoDeleteAt())) {
            throw new TrashException(TrashError.TRASH_ENTRY_NOT_FOUND);
        }
        TrashRestoreResponse result = entry.getFile() != null
                ? restoreFile(entry, userId, now)
                : restoreFolder(entry, userId, now);
        trashStorage.remove(entry);
        operationLogService.recordSuccess(new OperationContext(
                userId,
                "TRASH_RESTORE",
                result.objectType(),
                result.objectId(),
                ipAddress
        ));
        return result;
    }

    private TrashRestoreResponse restoreFile(TrashEntryEntity entry, UUID userId, java.time.Instant now) {
        FileEntity file = entry.getFile();
        List<FileFolderLinkEntity> links = fileStorage.locations(file.getId());
        FolderEntity sourceFolder = links.stream()
                .map(FileFolderLinkEntity::getFolder)
                .filter(folder -> !folder.isDeleted() && folder.getOwner().getId().equals(userId))
                .findFirst()
                .orElse(null);
        boolean restoredToRoot = sourceFolder == null
                && !entry.getOriginalPath().equals("/" + file.getName());
        String name = uniqueName(file.getName(), sourceFolder, userId, true);
        file.restore(name, now);
        if (restoredToRoot) {
            fileStorage.unlinkAll(file.getId());
        }
        listings.invalidate(userId, sourceFolder == null ? null : sourceFolder.getId());
        String restoredPath = sourceFolder == null
                ? "/" + name
                : sourceFolder.getFullPath() + "/" + name;
        return new TrashRestoreResponse(
                file.getId(),
                "FILE",
                name,
                restoredPath,
                restoredToRoot,
                restoredToRoot ? ROOT_FALLBACK_NOTIFICATION : null
        );
    }

    private TrashRestoreResponse restoreFolder(
            TrashEntryEntity entry,
            UUID userId,
            java.time.Instant now
    ) {
        FolderEntity root = entry.getFolder();
        FolderEntity oldParent = root.getParent();
        FolderEntity newParent = oldParent != null
                && !oldParent.isDeleted()
                && oldParent.getOwner().getId().equals(userId)
                ? oldParent
                : null;
        boolean restoredToRoot = newParent == null && !entry.getOriginalPath().equals("/" + root.getName());
        String oldRootPath = root.getFullPath();
        String name = uniqueName(root.getName(), newParent, userId, false);
        String newRootPath = newParent == null ? "/" + name : newParent.getFullPath() + "/" + name;

        List<UUID> subtreeIds = folderStorage.subtreeIds(userId, root.getId());
        List<FolderEntity> folders = folderStorage.subtreeFolders(subtreeIds);
        Set<UUID> independentlyTrashedFolderIds = trashStorage.forFolders(subtreeIds).stream()
                .map(trash -> trash.getFolder().getId())
                .filter(id -> !id.equals(root.getId()))
                .collect(HashSet::new, Set::add, Set::addAll);
        List<FileEntity> files = fileStorage.allInFolders(userId, subtreeIds);
        Set<UUID> independentlyTrashedFileIds = trashStorage.forFiles(
                        files.stream().map(FileEntity::getId).toList()
                ).stream()
                .map(trash -> trash.getFile().getId())
                .collect(HashSet::new, Set::add, Set::addAll);

        root.restore(newParent, name, newRootPath, now);
        for (FolderEntity folder : folders) {
            if (folder.getId().equals(root.getId())) {
                continue;
            }
            if (!hasTrashedAncestorOrSelf(folder, independentlyTrashedFolderIds)) {
                String rebasedPath = newRootPath + folder.getFullPath().substring(oldRootPath.length());
                folder.restore(folder.getParent(), folder.getName(), rebasedPath, now);
            }
        }

        Set<UUID> restoredFolderIds = new LinkedHashSet<>();
        folders.stream()
                .filter(folder -> !folder.isDeleted())
                .map(FolderEntity::getId)
                .forEach(restoredFolderIds::add);
        for (FileEntity file : files) {
            if (!file.isDeleted() || independentlyTrashedFileIds.contains(file.getId())) {
                continue;
            }
            boolean underIndependentlyTrashedFolder = fileStorage.locations(file.getId()).stream()
                    .map(link -> link.getFolder().getId())
                    .anyMatch(folderId -> hasTrashedFolderAncestor(
                            folderId,
                            folders,
                            independentlyTrashedFolderIds
                    ));
            if (!underIndependentlyTrashedFolder) {
                file.restore(file.getName(), now);
            }
        }

        folderStorage.saveAll(folders);
        fileStorage.saveAll(files);
        evictFolderTree(userId, restoredFolderIds, newParent);
        String restoredPath = newRootPath;
        return new TrashRestoreResponse(
                root.getId(),
                "FOLDER",
                name,
                restoredPath,
                restoredToRoot,
                restoredToRoot ? ROOT_FALLBACK_NOTIFICATION : null
        );
    }

    private String uniqueName(String originalName, FolderEntity parent, UUID userId, boolean file) {
        UUID parentId = parent == null ? null : parent.getId();
        return file
                ? COPY_NAMES.uniqueFileName(originalName, name -> folderStorage.nameTaken(userId, parentId, name))
                : COPY_NAMES.uniqueFolderName(originalName, name -> folderStorage.nameTaken(userId, parentId, name));
    }

    private static boolean hasTrashedAncestorOrSelf(
            FolderEntity folder,
            Set<UUID> trashedFolderIds
    ) {
        for (FolderEntity current = folder; current != null; current = current.getParent()) {
            if (trashedFolderIds.contains(current.getId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTrashedFolderAncestor(
            UUID folderId,
            List<FolderEntity> folders,
            Set<UUID> trashedFolderIds
    ) {
        FolderEntity folder = folders.stream()
                .filter(candidate -> candidate.getId().equals(folderId))
                .findFirst()
                .orElse(null);
        return folder != null && hasTrashedAncestorOrSelf(folder, trashedFolderIds);
    }

    private void evictFolderTree(UUID userId, Collection<UUID> folderIds, FolderEntity parent) {
        listings.invalidate(userId, parent == null ? null : parent.getId());
        folderIds.forEach(folderId -> listings.invalidate(userId, folderId));
    }

    private long folderTrashSize(TrashEntryEntity entry) {
        UUID ownerId = entry.getOwner().getId();
        UUID rootId = entry.getFolder().getId();
        List<UUID> subtree = folderStorage.subtreeIds(ownerId, rootId);
        if (subtree.isEmpty()) {
            return 0;
        }
        Set<UUID> separateFolders = new HashSet<>();
        trashStorage.forFolders(subtree).forEach(item -> {
            UUID id = item.getFolder().getId();
            if (!id.equals(rootId)) {
                separateFolders.add(id);
            }
        });
        List<UUID> included = folderStorage.subtreeFolders(subtree).stream()
                .filter(folder -> !hasTrashedAncestorOrSelf(folder, separateFolders))
                .map(FolderEntity::getId)
                .toList();
        if (included.isEmpty()) {
            return 0;
        }
        List<FileEntity> files = fileStorage.allInFolders(ownerId, included);
        if (files.isEmpty()) {
            return 0;
        }
        Set<UUID> separateFiles = new HashSet<>();
        trashStorage.forFiles(files.stream().map(FileEntity::getId).toList())
                .forEach(item -> separateFiles.add(item.getFile().getId()));
        return files.stream()
                .filter(FileEntity::isDeleted)
                .filter(file -> !separateFiles.contains(file.getId()))
                .mapToLong(FileEntity::getSizeBytes)
                .sum();
    }

    private TrashItemResponse toResponse(TrashEntryEntity entry, java.time.Instant now) {
        boolean file = entry.getFile() != null;
        String name = file ? entry.getFile().getName() : entry.getFolder().getName();
        long size = file ? entry.getFile().getSizeBytes() : folderTrashSize(entry);
        long secondsLeft = Duration.between(now, entry.getAutoDeleteAt()).getSeconds();
        long daysLeft = secondsLeft <= 0 ? 0 : (secondsLeft + 86_399) / 86_400;
        return new TrashItemResponse(
                entry.getId(),
                file ? "FILE" : "FOLDER",
                file ? entry.getFile().getId() : entry.getFolder().getId(),
                name,
                entry.getOriginalPath(),
                size,
                entry.getDeletedAt(),
                daysLeft
        );
    }
}
