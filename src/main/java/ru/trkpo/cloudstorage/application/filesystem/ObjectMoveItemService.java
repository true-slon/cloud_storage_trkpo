package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Service;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.TrashException;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectMoveItemService {

    private final FileRepository fileRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final FolderRepository folderRepository;
    private final CacheInvalidator cacheInvalidator;
    private final ClockPort clock;
    private final TrashService trashService;

    public ObjectMoveItemService(
            FileRepository fileRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            FolderRepository folderRepository,
            CacheInvalidator cacheInvalidator,
            ClockPort clock,
            TrashService trashService
    ) {
        this.fileRepository = fileRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.folderRepository = folderRepository;
        this.cacheInvalidator = cacheInvalidator;
        this.clock = clock;
        this.trashService = trashService;
    }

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
        ObjectMoveStatus status = switch (object.type()) {
            case FILE -> moveFile(userId, object, destination, ipAddress);
            case FOLDER -> moveFolder(userId, object, destination, ipAddress);
        };
        return status;
    }

    private ObjectMoveStatus moveFile(
            UUID userId,
            ObjectReference object,
            FolderEntity destination,
            String ipAddress
    ) {
        UUID destinationId = destination == null ? null : destination.getId();
        UUID fileId = object.id();
        var file = fileRepository.findByIdAndOwner_Id(fileId, userId)
                .orElseThrow(() -> missingOrForeignFile(fileId));
        if (file.isDeleted()) {
            throw new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND);
        }

        var links = fileFolderLinkRepository.findByFile_Id(fileId);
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
                ? validateFileName(object.newName())
                : file.getName();
        boolean renamed = !targetName.equals(file.getName());
        if (folderRepository.existsSiblingNamed(userId, destinationId, targetName)
                || (destination == null
                ? !fileRepository.findRootConflicts(userId, targetName, fileId).isEmpty()
                : fileRepository.existsInFolderWithNameExcludingFile(
                userId,
                destinationId,
                targetName,
                fileId
        ))) {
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
        fileRepository.saveAndFlush(file);


        var destinationLink = links.stream()
                .filter(link -> link.getFolder().getId().equals(destinationId))
                .findFirst();
        var linksToRemove = links.stream()
                .filter(link -> !link.getFolder().getId().equals(destinationId))
                .toList();
        if (!linksToRemove.isEmpty()) {
            fileFolderLinkRepository.deleteAll(linksToRemove);
            fileFolderLinkRepository.flush();
        }
        if (destination != null && destinationLink.isEmpty()) {
            fileFolderLinkRepository.saveAndFlush(new FileFolderLinkEntity(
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
                ? validateFolderName(object.newName())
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
        if (folderRepository.existsSiblingNamedExcludingFolder(
                userId,
                destinationId,
                targetName,
                folderId
        ) || (destination == null ? fileRepository.existsAtRootWithName(userId, targetName)
                : fileRepository.existsInFolderWithName(userId, destinationId, targetName))) {
            return conflictOrFail(replace);
        }
        if (alreadyInDestination && !renamed) {
            return ObjectMoveStatus.UNCHANGED;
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
            String updatedName = affected.getId().equals(folderId) ? targetName : affected.getName();
            affected.updateLocation(updatedParent, updatedName, updatedPath, now);
            affectedFolderIds.add(affected.getId());
        }

        folderRepository.saveAllAndFlush(affectedFolders);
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
        List<UUID> conflictingFileIds = destination == null
                ? fileRepository.findRootConflicts(userId, name, excludedFileId)
                : excludedFileId == null
                ? fileRepository.findIdsInFolderWithName(userId, destinationId, name)
                : fileRepository.findIdsInFolderWithNameExcludingFile(
                userId,
                destinationId,
                name,
                excludedFileId
        );
        List<FolderEntity> conflictingFolders = excludedFolderId == null
                ? folderRepository.findSiblingsNamed(userId, destinationId, name)
                : folderRepository.findSiblingsNamedExcludingFolder(
                userId,
                destinationId,
                name,
                excludedFolderId
        );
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

    private static String validateFileName(String input) {
        if (input == null || input.isBlank()) {
            throw new ObjectMoveException(ObjectMoveError.INVALID_REQUEST);
        }
        String name = input.strip();
        if (name.isBlank()
                || ".".equals(name)
                || "..".equals(name)
                || name.indexOf('/') >= 0
                || name.indexOf('\\') >= 0
                || name.codePointCount(0, name.length()) > 255
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ObjectMoveException(ObjectMoveError.INVALID_REQUEST);
        }
        return name;
    }

    private static String validateFolderName(String input) {
        if (input == null || input.isBlank()) {
            throw new ObjectMoveException(ObjectMoveError.INVALID_REQUEST);
        }
        String name = input.strip();
        if (name.isBlank()
                || name.codePointCount(0, name.length()) > 255
                || !name.codePoints().allMatch(codePoint ->
                Character.isLetterOrDigit(codePoint)
                        || codePoint == ' '
                        || codePoint == '-'
                        || codePoint == '_')) {
            throw new ObjectMoveException(ObjectMoveError.INVALID_REQUEST);
        }
        return name;
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId, ObjectMoveError missingError) {
        FolderEntity folder = folderRepository.findByIdAndOwner_Id(folderId, userId)
                .orElseThrow(() -> folderRepository.existsById(folderId)
                        ? new ObjectMoveException(ObjectMoveError.ACCESS_DENIED)
                        : new ObjectMoveException(missingError));
        if (folder.isDeleted()) {
            throw new ObjectMoveException(missingError);
        }
        return folder;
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
