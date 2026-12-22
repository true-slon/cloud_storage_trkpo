package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.TrashException;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ObjectMoveItemService {

    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final FolderListingStorage listings;
    private final ClockPort clock;
    private final TrashService trashService;

    @Transactional(propagation = Propagation.MANDATORY)
    public ObjectMoveStatus move(
            UUID userId,
            ObjectReference object,
            UUID destinationFolderId,
            String ipAddress
    ) {
        FolderEntity destination = destinationFolderId == null ? null : requireOwnedFolder(
                destinationFolderId,
                userId,
                ObjectMoveError.TARGET_FOLDER_NOT_FOUND
        );
        return switch (object.type()) {
            case FILE -> moveFile(userId, object, destination, ipAddress);
            case FOLDER -> moveFolder(userId, object, destination, ipAddress);
        };
    }

    private ObjectMoveStatus moveFile(
            UUID userId,
            ObjectReference object,
            FolderEntity destination,
            String ipAddress
    ) {
        UUID destinationId = destination == null ? null : destination.getId();
        UUID fileId = object.id();
        var file = fileStorage.lockOwned(fileId, userId)
                .orElseThrow(() -> missingOrForeignFile(fileId));
        if (file.isDeleted()) {
            throw new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND);
        }

        var links = fileStorage.locations(fileId);
        if (links.stream().anyMatch(link -> !link.getFolder().getOwner().getId().equals(userId))) {
            throw new ObjectMoveException(ObjectMoveError.ACCESS_DENIED);
        }
        if (object.resolution() == MoveConflictResolution.SKIP) {
            return ObjectMoveStatus.SKIPPED;
        }
        boolean replace = object.resolution() == MoveConflictResolution.REPLACE;
        if (replace && !trashConflictingObjects(
                userId,
                destination,
                file.getName(),
                fileId,
                null,
                links.stream().map(link -> link.getFolder().getFullPath()).toList(),
                ipAddress
        )) {
            return ObjectMoveStatus.CONFLICT;
        }

        String targetName = object.resolution() == MoveConflictResolution.RENAME
                ? validateName(NameValidator.withInheritedExtension(object.newName(),
                        NameValidator.splitFileName(file.getName()).extension()), true)
                : file.getName();
        boolean renamed = !targetName.equals(file.getName());
        if (folderStorage.folderExists(userId, destinationId, targetName)
                || fileStorage.nameTakenByOther(userId, destinationId, targetName, fileId)) {
            return conflictOrFail(replace);
        }

        boolean alreadyOnlyInDestination = destination == null ? links.isEmpty() : !links.isEmpty()
                && links.stream().allMatch(link -> link.getFolder().getId().equals(destinationId));
        if (alreadyOnlyInDestination && !renamed) {
            return ObjectMoveStatus.UNCHANGED;
        }

        var now = clock.now(); 
        if (renamed) { 
            file.rename(targetName, now); 
        } else { 
            file.markModified(now); 
        } 
        fileStorage.save(file);

        var destinationLink = links.stream()
                .filter(link -> link.getFolder().getId().equals(destinationId))
                .findFirst();
        var linksToRemove = links.stream()
                .filter(link -> !link.getFolder().getId().equals(destinationId))
                .toList();
        if (!linksToRemove.isEmpty()) {
            fileStorage.unlink(linksToRemove);
        }
        if (destination != null && destinationLink.isEmpty()) {
            fileStorage.link(new FileFolderLinkEntity(
                    new FileFolderLinkId(fileId, destinationId),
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
        affectedFolderIds.add(destinationId);
        invalidateListings(userId, affectedFolderIds);
        return ObjectMoveStatus.MOVED;
    }

    private ObjectMoveStatus moveFolder(
            UUID userId,
            ObjectReference object,
            FolderEntity destination,
            String ipAddress
    ) {
        UUID destinationId = destination == null ? null : destination.getId();
        UUID folderId = object.id();
        FolderEntity folder = requireOwnedFolder(folderId, userId, ObjectMoveError.OBJECT_NOT_FOUND);
        if (object.resolution() == MoveConflictResolution.SKIP) {
            return ObjectMoveStatus.SKIPPED;
        }
        boolean replace = object.resolution() == MoveConflictResolution.REPLACE;

        String targetName = object.resolution() == MoveConflictResolution.RENAME
                ? validateName(object.newName(), false)
                : folder.getName();
        boolean renamed = !targetName.equals(folder.getName());
        boolean alreadyInDestination = folder.getParent() == null ? destination == null : folder.getParent().getId().equals(destinationId);

        String oldPath = folder.getFullPath();
        String newPath = (destination == null ? "" : destination.getFullPath()) + "/" + targetName;
        String destinationPath = destination == null ? "" : destination.getFullPath();
        if (destinationPath.equals(oldPath) || destinationPath.startsWith(oldPath + "/")) {
            throw new ObjectMoveException(ObjectMoveError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT);
        }
        if (replace && !trashConflictingObjects(
                userId,
                destination,
                folder.getName(),
                null,
                folderId,
                List.of(oldPath),
                ipAddress
        )) {
            return ObjectMoveStatus.CONFLICT;
        }
        if (folderStorage.nameTakenByOther(userId, destinationId, targetName, folderId)) {
            return conflictOrFail(replace);
        }
        if (alreadyInDestination && !renamed) {
            return ObjectMoveStatus.UNCHANGED;
        }

        var affectedFolders = new ArrayList<FolderEntity>();
        affectedFolders.add(folder);
        affectedFolders.addAll(folderStorage.descendants(
                userId,
                oldPath + "/"
        ));

        var now = clock.now();
        Set<UUID> affectedFolderIds = new HashSet<>();
        UUID sourceParentId = folder.getParent() == null ? null : folder.getParent().getId();
        for (FolderEntity affected : affectedFolders) {
            if (affected.isDeleted()) {
                continue;
            }
            String updatedPath = newPath + affected.getFullPath().substring(oldPath.length());
            FolderEntity updatedParent = affected.getId().equals(folderId)
                    ? destination
                    : affected.getParent();
            String updatedName = affected.getId().equals(folderId) ? targetName : affected.getName();
            affected.updateLocation(updatedParent, updatedName, updatedPath, now);
            affectedFolderIds.add(affected.getId());
        }

        folderStorage.saveSubtree(affectedFolders);
        affectedFolderIds.add(sourceParentId);
        affectedFolderIds.add(destinationId);
        invalidateListings(userId, affectedFolderIds);
        return ObjectMoveStatus.MOVED;
    }

    /**
     * Sends the active objects that occupy the target name in the destination folder to the trash.
     *
     * @return false when replacement is impossible because a conflicting folder contains the moved
     * object itself; nothing is changed in that case and the caller reports a conflict.
     */
    private boolean trashConflictingObjects(
            UUID userId,
            FolderEntity destination,
            String name,
            UUID excludedFileId,
            UUID excludedFolderId,
            Collection<String> movedObjectPaths,
            String ipAddress
    ) {
        UUID destinationId = destination == null ? null : destination.getId();
        var conflictingFileIds = fileStorage.conflictIds(userId, destinationId, name, excludedFileId);
        var conflictingFolders = folderStorage.conflicts(userId, destinationId, name, excludedFolderId);
        if (conflictingFileIds.isEmpty() && conflictingFolders.isEmpty()) {
            return true;
        }
        if (conflictingFolders.stream().anyMatch(folder -> containsAnyPath(folder, movedObjectPaths))) {
            return false;
        }
        try {
            trashService.moveToTrash(new MoveToTrashCommand(
                    userId,
                    conflictingFileIds,
                    conflictingFolders.stream().map(FolderEntity::getId).toList(),
                    ipAddress
            ));
        } catch (TrashException exception) {
            throw toMoveException(exception);
        }
        return true;
    }

    private static boolean containsAnyPath(FolderEntity folder, Collection<String> paths) {
        String folderPath = folder.getFullPath();
        return paths.stream().anyMatch(path -> path.equals(folderPath) || path.startsWith(folderPath + "/"));
    }

    private static ObjectMoveException toMoveException(TrashException exception) {
        return switch (exception.getError()) {
            case ACCESS_DENIED -> new ObjectMoveException(ObjectMoveError.ACCESS_DENIED);
            case FILE_NOT_FOUND, FOLDER_NOT_FOUND -> new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND);
            default -> new ObjectMoveException(ObjectMoveError.MOVE_FAILED);
        };
    }

    /**
     * After a successful replacement no conflict may remain. If one does, fail so that the
     * surrounding transaction rolls back the already trashed objects instead of leaving a half-done replace.
     */
    private static ObjectMoveStatus conflictOrFail(boolean replace) {
        if (replace) {
            throw new ObjectMoveException(ObjectMoveError.MOVE_FAILED);
        }
        return ObjectMoveStatus.CONFLICT;
    }

    private static String validateName(String input, boolean file) {
        if (NameValidator.validate(input, file).isPresent()) {
            throw new ObjectMoveException(ObjectMoveError.INVALID_REQUEST);
        }
        return NameValidator.normalize(input);
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId, ObjectMoveError missingError) {
        FolderEntity folder = folderStorage.findOwned(folderId, userId)
                .orElseThrow(() -> folderStorage.exists(folderId)
                        ? new ObjectMoveException(ObjectMoveError.ACCESS_DENIED)
                        : new ObjectMoveException(missingError));
        if (folder.isDeleted()) {
            throw new ObjectMoveException(missingError);
        }
        return folder;
    }

    private ObjectMoveException missingOrForeignFile(UUID fileId) {
        return fileStorage.exists(fileId)
                ? new ObjectMoveException(ObjectMoveError.ACCESS_DENIED)
                : new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND);
    }

    private void invalidateListings(UUID userId, Set<UUID> folderIds) {
        folderIds.forEach(folderId -> listings.invalidate(userId, folderId));
    }

}
