package ru.trkpo.cloudstorage.application.trash;

import ru.trkpo.cloudstorage.persistence.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.filesystem.FolderService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class TrashRecoveryService {

    private static final int MAX_NAME_CODE_POINTS = 255;
    private static final String ROOT_FALLBACK_NOTIFICATION =
            "Исходная папка недоступна, объект восстановлен в корневую папку";

    private final TrashEntryRepository trashEntryRepository;
    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final ClockPort clock;
    private final CacheInvalidator cacheInvalidator;
    private final OperationLogService operationLogService;

    private final UserRepository userRepository;

    public TrashRecoveryService(
            UserRepository userRepository,
            TrashEntryRepository trashEntryRepository,
            FileRepository fileRepository,
            FolderRepository folderRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            ClockPort clock,
            CacheInvalidator cacheInvalidator,
            OperationLogService operationLogService
    ) {
        this.userRepository = userRepository;
        this.trashEntryRepository = trashEntryRepository;
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.clock = clock;
        this.cacheInvalidator = cacheInvalidator;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public List<TrashItemResponse> list(UUID userId, String ipAddress) {
        var now = clock.now();
        List<TrashItemResponse> items = trashEntryRepository
                .findByOwner_IdOrderByDeletedAtDesc(userId).stream()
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
        userRepository.lockOwner(userId);
        TrashEntryEntity entry = trashEntryRepository.lockByIdAndOwnerId(trashEntryId, userId)
                .orElseThrow(() -> new TrashException(TrashError.TRASH_ENTRY_NOT_FOUND));
        var now = clock.now();
        TrashRestoreResponse result = entry.getFile() != null
                ? restoreFile(entry, userId, now)
                : restoreFolder(entry, userId, now);
        trashEntryRepository.delete(entry);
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
        List<FileFolderLinkEntity> links = fileFolderLinkRepository.findByFile_Id(file.getId());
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
            fileFolderLinkRepository.deleteByFile_Id(file.getId());
        }
        evictListing(userId, sourceFolder == null ? null : sourceFolder.getId());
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
        boolean restoredToRoot = oldParent != null && newParent == null;
        String oldRootPath = root.getFullPath();
        String name = uniqueName(root.getName(), newParent, userId, false);
        String newRootPath = newParent == null ? "/" + name : newParent.getFullPath() + "/" + name;

        List<UUID> subtreeIds = folderRepository.findSubtreeIds(userId, root.getId());
        List<FolderEntity> folders = folderRepository.findByIdIn(subtreeIds);
        Set<UUID> independentlyTrashedFolderIds = trashEntryRepository
                .findByFolder_IdIn(subtreeIds).stream()
                .map(trash -> trash.getFolder().getId())
                .filter(id -> !id.equals(root.getId()))
                .collect(HashSet::new, Set::add, Set::addAll);
        List<FileEntity> files = fileFolderLinkRepository.findFilesInFolders(userId, subtreeIds);
        Set<UUID> independentlyTrashedFileIds = trashEntryRepository.findByFile_IdIn(
                        files.stream().map(FileEntity::getId).toList()
                ).stream()
                .map(trash -> trash.getFile().getId())
                .collect(HashSet::new, Set::add, Set::addAll);

        root.restore(newParent, name, newRootPath, now);
        for (FolderEntity folder : folders) {
            if (folder.getId().equals(root.getId())) {
                continue;
            }
            String rebasedPath = newRootPath + folder.getFullPath().substring(oldRootPath.length());
            if (hasTrashedAncestorOrSelf(folder, independentlyTrashedFolderIds)) {
                folder.updateFullPath(rebasedPath, now);
            } else {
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
            boolean underIndependentlyTrashedFolder = fileFolderLinkRepository
                    .findByFile_Id(file.getId()).stream()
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

        folderRepository.saveAll(folders);
        fileRepository.saveAll(files);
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
        if (!hasNameConflict(originalName, parent, userId)) {
            return originalName;
        }
        for (int suffix = 1; suffix > 0; suffix++) {
            String candidate = file
                    ? fileNameWithSuffix(originalName, suffix)
                    : folderNameWithSuffix(originalName, suffix);
            if (!hasNameConflict(candidate, parent, userId)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not generate a unique restored name");
    }

    private boolean hasNameConflict(String name, FolderEntity parent, UUID userId) {
        UUID parentId = parent == null ? null : parent.getId();
        return folderRepository.existsSiblingNamed(userId, parentId, name)
                || (parent == null
                ? fileRepository.existsAtRootWithName(userId, name)
                : fileRepository.existsInFolderWithName(userId, parentId, name));
    }

    private static String fileNameWithSuffix(String name, int suffix) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        String tag = " (" + suffix + ")";
        int extensionCapacity = Math.max(0, MAX_NAME_CODE_POINTS - tag.length());
        extension = truncateCodePoints(extension, extensionCapacity);
        int baseCapacity = Math.max(
                1,
                MAX_NAME_CODE_POINTS - codePointLength(tag) - codePointLength(extension)
        );
        return truncateCodePoints(base, baseCapacity) + tag + extension;
    }

    private static String folderNameWithSuffix(String name, int suffix) {
        String tag = " (" + suffix + ")";
        return truncateCodePoints(name, Math.max(1, MAX_NAME_CODE_POINTS - codePointLength(tag)))
                + tag;
    }

    private static String truncateCodePoints(String value, int maxCodePoints) {
        int length = value.codePointCount(0, value.length());
        return length <= maxCodePoints
                ? value
                : value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }

    private static int codePointLength(String value) {
        return value.codePointCount(0, value.length());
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
        if (parent == null) {
            evictListing(userId, null);
        } else {
            evictListing(userId, parent.getId());
        }
        folderIds.forEach(folderId -> evictListing(userId, folderId));
    }

    private void evictListing(UUID userId, UUID parentId) {
        cacheInvalidator.evictAfterCommit(FolderService.cacheKey(userId, parentId));
    }

    private long folderTrashSize(TrashEntryEntity entry) {
        UUID ownerId = entry.getOwner().getId();
        UUID rootId = entry.getFolder().getId();
        List<UUID> subtree = folderRepository.findSubtreeIds(ownerId, rootId);
        if (subtree.isEmpty()) {
            return 0;
        }
        Set<UUID> separateFolders = new HashSet<>();
        trashEntryRepository.findByFolder_IdIn(subtree).forEach(item -> {
            UUID id = item.getFolder().getId();
            if (!id.equals(rootId)) {
                separateFolders.add(id);
            }
        });
        List<UUID> included = folderRepository.findByIdIn(subtree).stream()
                .filter(folder -> !hasTrashedAncestorOrSelf(folder, separateFolders))
                .map(FolderEntity::getId)
                .toList();
        if (included.isEmpty()) {
            return 0;
        }
        List<FileEntity> files = fileFolderLinkRepository.findFilesInFolders(ownerId, included);
        if (files.isEmpty()) {
            return 0;
        }
        Set<UUID> separateFiles = new HashSet<>();
        trashEntryRepository.findByFile_IdIn(files.stream().map(FileEntity::getId).toList())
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
