package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Service;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectMoveItemService {

    private final FileRepository fileRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final FolderRepository folderRepository;
    private final CacheInvalidator cacheInvalidator;
    private final ClockPort clock;

    public ObjectMoveItemService(
            FileRepository fileRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            FolderRepository folderRepository,
            CacheInvalidator cacheInvalidator,
            ClockPort clock
    ) {
        this.fileRepository = fileRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.folderRepository = folderRepository;
        this.cacheInvalidator = cacheInvalidator;
        this.clock = clock;
    }

    public ObjectMoveStatus move(
            UUID userId,
            ObjectReference object,
            UUID destinationFolderId
    ) {
        FolderEntity destination = destinationFolderId == null
                ? null
                : requireOwnedFolder(destinationFolderId, userId, ObjectMoveError.TARGET_FOLDER_NOT_FOUND);
        ObjectMoveStatus status = switch (object.type()) {
            case FILE -> moveFile(userId, object.id(), destination);
            case FOLDER -> moveFolder(userId, object.id(), destination);
        };
        return status;
    }

    private ObjectMoveStatus moveFile(UUID userId, UUID fileId, FolderEntity destination) {
        var file = fileRepository.findByIdAndOwner_Id(fileId, userId)
                .orElseThrow(() -> missingOrForeignFile(fileId));
        if (file.isDeleted()) {
            throw new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND);
        }

        var links = fileFolderLinkRepository.findAllByFile_Id(fileId);
        if (links.stream().anyMatch(link -> !link.getFolder().getOwner().getId().equals(userId))) {
            throw new ObjectMoveException(ObjectMoveError.ACCESS_DENIED);
        }
        boolean alreadyOnlyInDestination = destination == null
                ? links.isEmpty()
                : !links.isEmpty()
                        && links.stream().allMatch(link -> link.getFolder().getId().equals(destination.getId()));
        if (alreadyOnlyInDestination) {
            return ObjectMoveStatus.UNCHANGED;
        }

        var linksToRemove = links.stream()
                .filter(link -> destination == null || !link.getFolder().getId().equals(destination.getId()))
                .toList();
        if (!linksToRemove.isEmpty()) {
            fileFolderLinkRepository.deleteAll(linksToRemove);
            fileFolderLinkRepository.flush();
        }
        if (destination != null && links.stream().noneMatch(
                link -> link.getFolder().getId().equals(destination.getId())
        )) {
            fileFolderLinkRepository.saveAndFlush(new FileFolderLinkEntity(
                    new FileFolderLinkId(fileId, destination.getId()),
                    file,
                    destination,
                    clock.now()
            ));
        }

        Set<UUID> affectedFolderIds = new HashSet<>();
        links.forEach(link -> affectedFolderIds.add(link.getFolder().getId()));
        if (links.isEmpty() || destination == null) {
            affectedFolderIds.add(null);
        }
        if (destination != null) {
            affectedFolderIds.add(destination.getId());
        }
        invalidateListings(userId, affectedFolderIds);
        return ObjectMoveStatus.MOVED;
    }

    private ObjectMoveStatus moveFolder(UUID userId, UUID folderId, FolderEntity destination) {
        FolderEntity folder = requireOwnedFolder(folderId, userId, ObjectMoveError.OBJECT_NOT_FOUND);
        UUID destinationId = destination == null ? null : destination.getId();
        UUID sourceParentId = folder.getParent() == null ? null : folder.getParent().getId();
        if (Objects.equals(sourceParentId, destinationId)) {
            return ObjectMoveStatus.UNCHANGED;
        }

        String oldPath = folder.getFullPath();
        String newPath = destination == null
                ? "/" + folder.getName()
                : destination.getFullPath() + "/" + folder.getName();
        String destinationPath = destination == null ? null : destination.getFullPath();
        if (destinationPath != null
                && (destinationPath.equals(oldPath) || destinationPath.startsWith(oldPath + "/"))) {
            throw new ObjectMoveException(ObjectMoveError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT);
        }

        var affectedFolders = new ArrayList<FolderEntity>();
        affectedFolders.add(folder);
        affectedFolders.addAll(folderRepository.findByOwner_IdAndFullPathStartingWith(
                userId,
                oldPath + "/"
        ));

        var now = clock.now();
        Set<UUID> affectedFolderIds = new HashSet<>();
        for (FolderEntity affected : affectedFolders) {
            String updatedPath = newPath + affected.getFullPath().substring(oldPath.length());
            FolderEntity updatedParent = affected.getId().equals(folderId)
                    ? destination
                    : affected.getParent();
            affected.updateLocation(updatedParent, updatedPath, now);
            affectedFolderIds.add(affected.getId());
        }

        folderRepository.saveAllAndFlush(affectedFolders);
        affectedFolderIds.add(sourceParentId);
        affectedFolderIds.add(destinationId);
        invalidateListings(userId, affectedFolderIds);
        return ObjectMoveStatus.MOVED;
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId, ObjectMoveError missingError) {
        return folderRepository.findByIdAndOwner_Id(folderId, userId)
                .orElseThrow(() -> folderRepository.existsById(folderId)
                        ? new ObjectMoveException(ObjectMoveError.ACCESS_DENIED)
                        : new ObjectMoveException(missingError));
    }

    private ObjectMoveException missingOrForeignFile(UUID fileId) {
        return fileRepository.existsById(fileId)
                ? new ObjectMoveException(ObjectMoveError.ACCESS_DENIED)
                : new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND);
    }

    private void invalidateListings(UUID userId, Set<UUID> folderIds) {
        folderIds.forEach(folderId -> cacheInvalidator.evictAfterCommit(
                FolderService.cacheKey(userId, folderId)
        ));
    }

}
