package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RenameService {

    private final UserStorage userStorage;
    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final NameService nameService;
    private final FileTypeDetector fileTypeDetector;
    private final FolderListingStorage listings;
    private final ClockPort clock;
    private final OperationLogService operationLogService;

    @Transactional
    public RenameDTOs.RenamedFileResponse renameFile(
            UUID userId,
            UUID fileId,
            String rawName,
            String ipAddress
    ) {
        userStorage.lockOwner(userId);
        OperationContext context = new OperationContext(
                userId,
                "FILE_RENAME",
                "FILE",
                fileId,
                ipAddress
        );
        try {
            FileEntity file = fileStorage.find(fileId)
                    .filter(candidate -> !candidate.isDeleted())
                    .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
            if (!Objects.equals(file.getOwner().getId(), userId)) {
                throw new FolderException(FolderError.ACCESS_DENIED);
            }

            String currentFullName = NameService.fullFileName(file);
            String currentExtension = NameValidator.splitFileName(currentFullName).extension();
            FileRenamePlan plan = FileRenamePlan.of(currentFullName, currentExtension, rawName);
            List<FileFolderLinkEntity> links = orderedLinks(fileId);

            if (!plan.changed()) {
                operationLogService.recordSuccess(context);
                return toFileResponse(file, links);
            }

            for (UUID parentFolderId : parentFolderIds(links)) {
                nameService.validateAndAssertUnique(
                        userId,
                        parentFolderId,
                        plan.targetName(),
                        ObjectType.FILE,
                        ObjectType.FILE,
                        fileId
                );
            }

            file.rename(plan.targetName(), clock.now());
            fileStorage.save(file);

            for (UUID parentFolderId : parentFolderIds(links)) {
                listings.invalidate(userId, parentFolderId);
            }
            operationLogService.recordSuccess(context);
            return toFileResponse(file, links);
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
    }

    @Transactional
    public FolderItemResponse renameFolder(
            UUID userId,
            UUID folderId,
            String rawName,
            String ipAddress
    ) {
        userStorage.lockOwner(userId);
        OperationContext context = new OperationContext(
                userId,
                "FOLDER_RENAME",
                "FOLDER",
                folderId,
                ipAddress
        );
        try {
            FolderEntity folder = folderStorage.find(folderId)
                    .filter(candidate -> !candidate.isDeleted())
                    .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
            if (!Objects.equals(folder.getOwner().getId(), userId)) {
                throw new FolderException(FolderError.ACCESS_DENIED);
            }

            String targetName = NameValidator.normalize(rawName);
            if (targetName.equals(folder.getName())) {
                operationLogService.recordSuccess(context);
                return FolderItemResponse.from(folder);
            }

            UUID parentId = folder.getParent() == null ? null : folder.getParent().getId();
            nameService.validateAndAssertUnique(
                    userId,
                    parentId,
                    targetName,
                    ObjectType.FOLDER,
                    ObjectType.FOLDER,
                    folderId
            );

            String oldPath = folder.getFullPath();
            String newPath = parentId == null
                    ? "/" + targetName
                    : folder.getParent().getFullPath() + "/" + targetName;
            String oldPrefix = oldPath + "/";
            List<FolderEntity> descendants = folderStorage.descendants(
                    userId,
                    oldPrefix
            );
            folder.rename(targetName, newPath, clock.now());
            folderStorage.save(folder);
            folderStorage.replacePathPrefix(userId, oldPrefix, newPath + "/");

            listings.invalidate(userId, folderId);
            for (FolderEntity descendant : descendants) {
                listings.invalidate(userId, descendant.getId());
            }
            listings.invalidate(userId, parentId);
            operationLogService.recordSuccess(context);
            return FolderItemResponse.from(folder);
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
    }

    private List<FileFolderLinkEntity> orderedLinks(UUID fileId) {
        return fileStorage.locations(fileId).stream()
                .sorted(Comparator.comparing(link -> link.getFolder().getFullPath()))
                .toList();
    }

    private static List<UUID> parentFolderIds(List<FileFolderLinkEntity> links) {
        if (links.isEmpty()) {
            return java.util.Collections.singletonList(null);
        }
        return links.stream().map(link -> link.getFolder().getId()).toList();
    }

    private RenameDTOs.RenamedFileResponse toFileResponse(
            FileEntity file,
            List<FileFolderLinkEntity> links
    ) {
        String fullName = NameService.fullFileName(file);
        NameValidator.NameParts parts = NameValidator.splitFileName(fullName);
        FileFolderLinkEntity link = links.isEmpty() ? null : links.getFirst();
        String parentPath = link == null ? "" : link.getFolder().getFullPath();
        return new RenameDTOs.RenamedFileResponse(
                file.getId(),
                parts.base(),
                parts.extension(),
                file.getMimeType(),
                fileTypeDetector.detectByName(fullName),
                file.getSizeBytes(),
                link == null ? null : link.getFolder().getId(),
                parentPath.isBlank() ? "/" + fullName : parentPath + "/" + fullName,
                FileCategory.fromMimeType(file.getMimeType()),
                file.getCreatedAt(),
                file.getUpdatedAt()
        );
    }
}
