package ru.trkpo.cloudstorage.application.trash;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.filesystem.FolderService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class TrashService {

    private static final Duration AUTO_DELETE_DELAY = Duration.ofDays(30);

    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final TrashEntryRepository trashEntryRepository;
    private final UserRepository userRepository;
    private final ClockPort clock;
    private final CacheInvalidator cacheInvalidator;
    private final OperationLogService operationLogService;

    public TrashService(
            FileRepository fileRepository,
            FolderRepository folderRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            TrashEntryRepository trashEntryRepository,
            UserRepository userRepository,
            ClockPort clock,
            CacheInvalidator cacheInvalidator,
            OperationLogService operationLogService
    ) {
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.trashEntryRepository = trashEntryRepository;
        this.userRepository = userRepository;
        this.clock = clock;
        this.cacheInvalidator = cacheInvalidator;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public MoveToTrashResult moveToTrash(MoveToTrashCommand command) {
        userRepository.lockOwner(command.userId());
        List<UUID> requestedFileIds = distinct(command.fileIds());
        List<UUID> requestedFolderIds = distinct(command.folderIds());
        if (requestedFileIds.isEmpty() && requestedFolderIds.isEmpty()) {
            throw new TrashException(TrashError.EMPTY_SELECTION);
        }

        List<FileEntity> selectedFiles = loadSelectedFiles(requestedFileIds, command.userId());
        List<FolderEntity> selectedFolders = loadSelectedFolders(
                requestedFolderIds,
                command.userId()
        );
        Set<UUID> selectedFolderIdSet = folderIds(selectedFolders);
        List<FolderEntity> rootFolders = selectedFolders.stream()
                .filter(folder -> !hasSelectedAncestor(folder, selectedFolderIdSet))
                .toList();

        List<UUID> foldersToDelete = new ArrayList<>();
        for (FolderEntity root : rootFolders) {
            foldersToDelete.addAll(folderRepository.findActiveSubtreeIds(
                    command.userId(),
                    root.getId()
            ));
        }
        foldersToDelete = distinct(foldersToDelete);
        Set<UUID> rootFolderIds = folderIds(rootFolders);
        if (!foldersToDelete.containsAll(rootFolderIds)) {
            throw new TrashException(TrashError.OBJECT_NOT_FOUND);
        }

        List<FileEntity> filesInDeletedFolders = foldersToDelete.isEmpty()
                ? List.of()
                : fileFolderLinkRepository.findActiveFilesInFolders(
                        command.userId(),
                        foldersToDelete
                );
        Set<UUID> filesInDeletedFoldersIds = fileIds(filesInDeletedFolders);
        List<FileEntity> filesToDelete = new ArrayList<>(filesInDeletedFolders);
        selectedFiles.stream()
                .filter(file -> !filesInDeletedFoldersIds.contains(file.getId()))
                .forEach(filesToDelete::add);

        var user = userRepository.getReferenceById(command.userId());
        var now = clock.now();
        var autoDeleteAt = now.plus(AUTO_DELETE_DELAY);
        List<TrashEntryEntity> entries = new ArrayList<>();
        rootFolders.forEach(folder -> entries.add(new TrashEntryEntity(
                user,
                null,
                folder,
                folder.getFullPath(),
                now,
                autoDeleteAt
        )));
        selectedFiles.stream()
                .filter(file -> !filesInDeletedFoldersIds.contains(file.getId()))
                .forEach(file -> entries.add(new TrashEntryEntity(
                        user,
                        file,
                        null,
                        originalFilePath(file),
                        now,
                        autoDeleteAt
                )));

        if (!filesToDelete.isEmpty()) {
            int updatedFiles = fileRepository.markDeleted(command.userId(), fileIds(filesToDelete));
            if (updatedFiles != filesToDelete.size()) {
                throw new TrashException(TrashError.OBJECT_NOT_FOUND);
            }
        }
        if (!foldersToDelete.isEmpty()) {
            int updatedFolders = folderRepository.markDeleted(command.userId(), foldersToDelete);
            if (updatedFolders != foldersToDelete.size()) {
                throw new TrashException(TrashError.OBJECT_NOT_FOUND);
            }
        }
        trashEntryRepository.saveAll(entries);
        evictListings(command.userId(), rootFolders, foldersToDelete, filesToDelete);
        entries.forEach(entry -> operationLogService.recordSuccess(new OperationContext(
                command.userId(),
                "TRASH_MOVE",
                entry.getFile() == null ? "FOLDER" : "FILE",
                entry.getFile() == null ? entry.getFolder().getId() : entry.getFile().getId(),
                command.ipAddress()
        )));
        return new MoveToTrashResult(entries.size());
    }

    private List<FileEntity> loadSelectedFiles(List<UUID> ids, UUID ownerId) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<FileEntity> files = fileRepository.findByIdIn(ids);
        if (files.size() != ids.size()) {
            throw new TrashException(TrashError.FILE_NOT_FOUND);
        }
        for (FileEntity file : files) {
            if (!file.getOwner().getId().equals(ownerId)) {
                throw new TrashException(TrashError.ACCESS_DENIED);
            }
            if (file.isDeleted()) {
                throw new TrashException(TrashError.OBJECT_NOT_FOUND);
            }
        }
        return files;
    }

    private List<FolderEntity> loadSelectedFolders(List<UUID> ids, UUID ownerId) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<FolderEntity> folders = folderRepository.findAllById(ids);
        if (folders.size() != ids.size()) {
            throw new TrashException(TrashError.FOLDER_NOT_FOUND);
        }
        for (FolderEntity folder : folders) {
            if (!folder.getOwner().getId().equals(ownerId)) {
                throw new TrashException(TrashError.ACCESS_DENIED);
            }
            if (folder.isDeleted()) {
                throw new TrashException(TrashError.OBJECT_NOT_FOUND);
            }
        }
        return folders;
    }

    private String originalFilePath(FileEntity file) {
        return fileFolderLinkRepository.findByFile_Id(file.getId()).stream()
                .findFirst()
                .map(link -> link.getFolder().getFullPath() + "/" + file.getName())
                .orElse("/" + file.getName());
    }

    private void evictListings(
            UUID userId,
            List<FolderEntity> rootFolders,
            List<UUID> foldersToDelete,
            List<FileEntity> filesToDelete
    ) {
        Set<UUID> listingFolderIds = new LinkedHashSet<>(foldersToDelete);
        rootFolders.stream()
                .map(FolderEntity::getParent)
                .filter(parent -> parent != null)
                .map(FolderEntity::getId)
                .forEach(listingFolderIds::add);
        boolean includesRootListing = rootFolders.stream()
                .anyMatch(folder -> folder.getParent() == null);
        for (FileEntity file : filesToDelete) {
            var links = fileFolderLinkRepository.findByFile_Id(file.getId());
            if (links.isEmpty()) {
                includesRootListing = true;
            } else {
                links.forEach(link -> listingFolderIds.add(link.getFolder().getId()));
            }
        }
        if (includesRootListing) {
            cacheInvalidator.evictAfterCommit(FolderService.cacheKey(userId, null));
        }
        listingFolderIds.forEach(folderId -> cacheInvalidator.evictAfterCommit(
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

    private static List<UUID> distinct(Collection<UUID> ids) {
        if (ids == null) {
            return List.of();
        }
        Set<UUID> uniqueIds = new LinkedHashSet<>();
        for (UUID id : ids) {
            if (id == null) {
                throw new TrashException(TrashError.INVALID_REQUEST);
            }
            uniqueIds.add(id);
        }
        return List.copyOf(uniqueIds);
    }

    private static Set<UUID> fileIds(List<FileEntity> files) {
        return files.stream()
                .map(FileEntity::getId)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
    }

    private static Set<UUID> folderIds(List<FolderEntity> folders) {
        return folders.stream()
                .map(FolderEntity::getId)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
    }
}
