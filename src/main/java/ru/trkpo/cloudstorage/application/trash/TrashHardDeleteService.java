package ru.trkpo.cloudstorage.application.trash;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TrashHardDeleteService {

    private final UserStorage userStorage;
    private final TrashStorage trashStorage;
    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final StorageCleanupQueue storageCleanupQueue;
    private final QuotaService quotaService;
    private final FolderListingStorage listings;
    private final OperationLogService operationLogService;

    @Transactional
    public PermanentDeleteResult deleteOne(UUID userId, UUID trashEntryId, String ipAddress) {
        userStorage.lockOwner(userId);
        TrashEntryEntity entry = trashStorage.lock(trashEntryId, userId)
                .orElseThrow(() -> new TrashException(TrashError.TRASH_ENTRY_NOT_FOUND));
        return deleteEntries(userId, List.of(entry), ipAddress);
    }

    @Transactional
    public PermanentDeleteResult emptyTrash(UUID userId, String ipAddress) {
        userStorage.lockOwner(userId);
        return deleteEntries(
                userId,
                trashStorage.lockAll(userId),
                ipAddress
        );
    }

    @Transactional
    public PermanentDeleteResult deleteExpiredEntries(UUID userId, Collection<UUID> trashEntryIds) {
        userStorage.lockOwner(userId);
        if (trashEntryIds.isEmpty()) {
            return new PermanentDeleteResult(0, 0, 0);
        }
        return deleteEntries(
                userId,
                trashStorage.lockEntries(trashEntryIds, userId),
                null
        );
    }

    private PermanentDeleteResult deleteEntries(
            UUID userId,
            List<TrashEntryEntity> entries,
            String ipAddress
    ) {
        if (entries.isEmpty()) {
            return new PermanentDeleteResult(0, 0, 0);
        }

        Set<UUID> selectedFolderIds = new LinkedHashSet<>();
        Map<UUID, FileEntity> filesById = new LinkedHashMap<>();
        List<OperationContext> operationContexts = new ArrayList<>();
        for (TrashEntryEntity entry : entries) {
            if (entry.getFile() != null) {
                filesById.put(entry.getFile().getId(), entry.getFile());
                operationContexts.add(new OperationContext(
                        userId,
                        "TRASH_PURGE",
                        "FILE",
                        entry.getFile().getId(),
                        ipAddress
                ));
            } else {
                selectedFolderIds.add(entry.getFolder().getId());
                operationContexts.add(new OperationContext(
                        userId,
                        "TRASH_PURGE",
                        "FOLDER",
                        entry.getFolder().getId(),
                        ipAddress
                ));
            }
        }

        Set<UUID> selectedFileIds = Set.copyOf(filesById.keySet());
        Set<UUID> folderIds = new LinkedHashSet<>();
        for (UUID rootFolderId : selectedFolderIds) {
            folderIds.addAll(folderStorage.subtreeIds(userId, rootFolderId));
        }
        // Every separate trash entry owns its subtree, even if its old parent is purged.
        List<FolderEntity> folders = new ArrayList<>();
        if (!folderIds.isEmpty()) {
            Set<UUID> separate = new LinkedHashSet<>();
            trashStorage.forFolders(folderIds)
                    .forEach(entry -> separate.add(entry.getFolder().getId()));
            for (FolderEntity folder : folderStorage.subtreeFolders(folderIds)) {
                if (belongsToSelection(folder, separate, selectedFolderIds)) {
                    folders.add(folder);
                }
            }
            Set<UUID> deleting = new LinkedHashSet<>();
            folders.forEach(folder -> deleting.add(folder.getId()));
            // The FK would otherwise cascade through independently deleted folders.
            folderStorage.detachDeletedChildren(deleting);
            // Deleting a folder cascades to its file links only. Leave independent files
            // and their original trash paths intact so they can be restored to the root.
            for (FileEntity file : fileStorage.allInFolders(userId, List.copyOf(deleting))) {
                filesById.putIfAbsent(file.getId(), file);
            }
            trashStorage.forFiles(filesById.keySet()).stream()
                    .filter(entry -> !selectedFileIds.contains(entry.getFile().getId()))
                    .forEach(entry -> filesById.remove(entry.getFile().getId()));
        }

        List<FolderEntity> folderRoots = folders.stream()
                .filter(folder -> selectedFolderIds.contains(folder.getId())).toList();
        long releasedBytes = filesById.values().stream()
                .mapToLong(FileEntity::getSizeBytes)
                .reduce(0L, Math::addExact);
        evictListings(userId, folders, folderRoots, filesById.values());

        filesById.values().forEach(storageCleanupQueue::enqueueFileContent);

        // Bulk deletes use the database cascades for links, child folders and trash entries.
        // Managed links and folders can otherwise keep references to entities marked for removal.
        fileStorage.deletePermanently(filesById.keySet());
        folderStorage.deletePermanently(folderRoots.stream().map(FolderEntity::getId).toList());
        quotaService.releaseUsedBytes(userId, releasedBytes);
        operationContexts.forEach(operationLogService::recordSuccess);
        return new PermanentDeleteResult(
                filesById.size(),
                folders.size(),
                releasedBytes
        );
    }

    private static boolean belongsToSelection(
            FolderEntity folder, Set<UUID> separate, Set<UUID> selected
    ) {
        for (FolderEntity current = folder; current != null; current = current.getParent()) {
            if (separate.contains(current.getId())) {
                return selected.contains(current.getId());
            }
        }
        throw new IllegalStateException("Missing trash root");
    }

    private void evictListings(
            UUID userId,
            List<FolderEntity> folders,
            List<FolderEntity> folderRoots,
            Collection<FileEntity> files
    ) {
        Set<UUID> folderListingIds = new LinkedHashSet<>();
        folders.stream().map(FolderEntity::getId).forEach(folderListingIds::add);
        boolean includesRootListing = false;
        folderRoots.stream().map(FolderEntity::getParent).forEach(parent -> {
            if (parent != null) {
                folderListingIds.add(parent.getId());
            }
        });
        includesRootListing = folderRoots.stream().anyMatch(folder -> folder.getParent() == null);
        for (FileEntity file : files) {
            var links = fileStorage.locations(file.getId());
            if (links.isEmpty()) {
                includesRootListing = true;
            } else {
                links.forEach(link -> folderListingIds.add(link.getFolder().getId()));
            }
        }
        if (includesRootListing) {
            listings.invalidate(userId, null);
        }
        folderListingIds.forEach(folderId -> listings.invalidate(userId, folderId));
    }

}
