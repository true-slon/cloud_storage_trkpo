package ru.trkpo.cloudstorage.application.trash;

import ru.trkpo.cloudstorage.persistence.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.filesystem.FolderService;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class TrashHardDeleteService {

    private final TrashEntryRepository trashEntryRepository;
    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final JdbcTemplate jdbc;
    private final QuotaService quotaService;
    private final CacheInvalidator cacheInvalidator;
    private final OperationLogService operationLogService;

    private final UserRepository userRepository;

    public TrashHardDeleteService(
            UserRepository userRepository,
            TrashEntryRepository trashEntryRepository,
            FileRepository fileRepository,
            FolderRepository folderRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            JdbcTemplate jdbc,
            QuotaService quotaService,
            CacheInvalidator cacheInvalidator,
            OperationLogService operationLogService
    ) {
        this.userRepository = userRepository;
        this.trashEntryRepository = trashEntryRepository;
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.jdbc = jdbc;
        this.quotaService = quotaService;
        this.cacheInvalidator = cacheInvalidator;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public PermanentDeleteResult deleteOne(UUID userId, UUID trashEntryId, String ipAddress) {
        userRepository.lockOwner(userId);
        TrashEntryEntity entry = trashEntryRepository.lockByIdAndOwnerId(trashEntryId, userId)
                .orElseThrow(() -> new TrashException(TrashError.TRASH_ENTRY_NOT_FOUND));
        return deleteEntries(userId, List.of(entry), ipAddress);
    }

    @Transactional
    public PermanentDeleteResult emptyTrash(UUID userId, String ipAddress) {
        userRepository.lockOwner(userId);
        return deleteEntries(
                userId,
                trashEntryRepository.lockAllByOwnerId(userId),
                ipAddress
        );
    }

    @Transactional
    public PermanentDeleteResult deleteExpiredEntries(UUID userId, Collection<UUID> trashEntryIds) {
        userRepository.lockOwner(userId);
        if (trashEntryIds.isEmpty()) {
            return new PermanentDeleteResult(0, 0, 0);
        }
        return deleteEntries(
                userId,
                trashEntryRepository.lockByIdInAndOwnerId(trashEntryIds, userId),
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

        Set<UUID> folderIds = new LinkedHashSet<>();
        for (UUID rootFolderId : selectedFolderIds) {
            folderIds.addAll(folderRepository.findSubtreeIds(userId, rootFolderId));
        }
        List<UUID> subtreeIds = List.copyOf(folderIds);
        List<FolderEntity> folders = subtreeIds.isEmpty()
                ? List.of()
                : folderRepository.findByIdIn(subtreeIds);
        List<FileEntity> subtreeFiles = subtreeIds.isEmpty()
                ? List.of()
                : fileFolderLinkRepository.findFilesInFolders(userId, subtreeIds);
        subtreeFiles.forEach(file -> filesById.put(file.getId(), file));

        List<FolderEntity> folderRoots = rootFoldersToDelete(selectedFolderIds, folders);
        long releasedBytes = filesById.values().stream()
                .mapToLong(FileEntity::getSizeBytes)
                .reduce(0L, Math::addExact);
        evictListings(userId, folders, folderRoots, filesById.values());

        for (FileEntity file : filesById.values()) {
            queueDeletion(file.getStorageObjectKey());
            queueDeletion("previews/" + file.getId() + ".webp");
            queueDeletion("previews/" + file.getId() + ".webm");
        }

        // Bulk deletes use the database cascades for links, child folders and trash entries.
        // Managed links and folders can otherwise keep references to entities marked for removal.
        fileRepository.deleteAllByIdInBatch(filesById.keySet());
        folderRepository.deleteAllByIdInBatch(folderRoots.stream().map(FolderEntity::getId).toList());
        quotaService.releaseUsedBytes(userId, releasedBytes);
        operationContexts.forEach(operationLogService::recordSuccess);
        return new PermanentDeleteResult(
                filesById.size(),
                folderIds.size(),
                releasedBytes
        );
    }

    private void queueDeletion(String key) {
        jdbc.update("""
                INSERT INTO pending_storage_cleanup (object_key, next_attempt_at)
                VALUES (?, CURRENT_TIMESTAMP)
                ON CONFLICT (object_key) DO NOTHING
                """, key);
    }

    private static List<FolderEntity> rootFoldersToDelete(
            Set<UUID> selectedFolderIds,
            List<FolderEntity> folders
    ) {
        return folders.stream()
                .filter(folder -> selectedFolderIds.contains(folder.getId()))
                .filter(folder -> !hasSelectedAncestor(folder, selectedFolderIds))
                .toList();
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
            var links = fileFolderLinkRepository.findByFile_Id(file.getId());
            if (links.isEmpty()) {
                includesRootListing = true;
            } else {
                links.forEach(link -> folderListingIds.add(link.getFolder().getId()));
            }
        }
        if (includesRootListing) {
            cacheInvalidator.evictAfterCommit(FolderService.cacheKey(userId, null));
        }
        folderListingIds.forEach(folderId -> cacheInvalidator.evictAfterCommit(
                FolderService.cacheKey(userId, folderId)
        ));
    }

    private static boolean hasSelectedAncestor(FolderEntity folder, Set<UUID> selectedFolderIds) {
        for (FolderEntity parent = folder.getParent(); parent != null; parent = parent.getParent()) {
            if (selectedFolderIds.contains(parent.getId())) {
                return true;
            }
        }
        return false;
    }
}
