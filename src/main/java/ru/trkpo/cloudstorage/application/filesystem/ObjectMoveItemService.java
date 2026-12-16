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
        FolderEntity destination = requireOwnedFolder(
                destinationFolderId,
                userId,
                ObjectMoveError.TARGET_FOLDER_NOT_FOUND
        );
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
        boolean alreadyOnlyInDestination = !links.isEmpty()
                && links.stream().allMatch(link -> link.getFolder().getId().equals(destination.getId()));
        if (alreadyOnlyInDestination) {
            return ObjectMoveStatus.UNCHANGED;
        }

        var now = clock.now();
        file.markModified(now);
        fileRepository.saveAndFlush(file);

        var destinationLink = links.stream()
                .filter(link -> link.getFolder().getId().equals(destination.getId()))
                .findFirst();
        var linksToRemove = links.stream()
                .filter(link -> !link.getFolder().getId().equals(destination.getId()))
                .toList();
        if (!linksToRemove.isEmpty()) {
            fileFolderLinkRepository.deleteAll(linksToRemove);
            fileFolderLinkRepository.flush();
        }
        if (destinationLink.isEmpty()) {
            fileFolderLinkRepository.saveAndFlush(new FileFolderLinkEntity(
                    new FileFolderLinkId(fileId, destination.getId()),
                    file,
                    destination,
                    now
            ));
        }

        Set<UUID> affectedFolderIds = new HashSet<>();
        links.forEach(link -> affectedFolderIds.add(link.getFolder().getId()));
        if (links.isEmpty()) {
            affectedFolderIds.add(null);
        }
        affectedFolderIds.add(destination.getId());
        invalidateListings(userId, affectedFolderIds);
        return ObjectMoveStatus.MOVED;
    }

    private ObjectMoveStatus moveFolder(UUID userId, UUID folderId, FolderEntity destination) {
        FolderEntity folder = requireOwnedFolder(folderId, userId, ObjectMoveError.OBJECT_NOT_FOUND);
        if (folder.getParent() != null && folder.getParent().getId().equals(destination.getId())) {
            return ObjectMoveStatus.UNCHANGED;
        }

        String oldPath = folder.getFullPath();
        String newPath = destination.getFullPath() + "/" + folder.getName();
        String destinationPath = destination.getFullPath();
        if (destinationPath.equals(oldPath) || destinationPath.startsWith(oldPath + "/")) {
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
        UUID sourceParentId = folder.getParent() == null ? null : folder.getParent().getId();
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
        affectedFolderIds.add(destination.getId());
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
