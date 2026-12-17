package ru.trkpo.cloudstorage.application.filesystem;

import ru.trkpo.cloudstorage.persistence.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class RenameService {

    private static final int MAX_EXTENSION_LENGTH = 50;

    private final FileRepository fileRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final FolderRepository folderRepository;
    private final NameService nameService;
    private final FileTypeDetector fileTypeDetector;
    private final CacheInvalidator cacheInvalidator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;

    private final UserRepository userRepository;

    public RenameService(
            UserRepository userRepository,
            FileRepository fileRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            FolderRepository folderRepository,
            NameService nameService,
            FileTypeDetector fileTypeDetector,
            CacheInvalidator cacheInvalidator,
            ClockPort clock,
            OperationLogService operationLogService
    ) {
        this.userRepository = userRepository;
        this.fileRepository = fileRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.folderRepository = folderRepository;
        this.nameService = nameService;
        this.fileTypeDetector = fileTypeDetector;
        this.cacheInvalidator = cacheInvalidator;
        this.clock = clock;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public RenameDTOs.RenamedFileResponse renameFile(
            UUID userId,
            UUID fileId,
            String rawName,
            String ipAddress
    ) {
        userRepository.lockOwner(userId);
        OperationContext context = new OperationContext(
                userId,
                "FILE_RENAME",
                "FILE",
                fileId,
                ipAddress
        );
        try {
            FileEntity file = fileRepository.findById(fileId)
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
            if (plan.extension() != null && plan.extension().length() > MAX_EXTENSION_LENGTH) {
                throw new FolderException(FolderError.NAME_TOO_LONG);
            }

            file.rename(plan.targetName(), clock.now());
            fileRepository.saveAndFlush(file);

            for (UUID parentFolderId : parentFolderIds(links)) {
                cacheInvalidator.evictAfterCommit(FolderService.cacheKey(userId, parentFolderId));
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
        userRepository.lockOwner(userId);
        OperationContext context = new OperationContext(
                userId,
                "FOLDER_RENAME",
                "FOLDER",
                folderId,
                ipAddress
        );
        try {
            FolderEntity folder = folderRepository.findById(folderId)
                .filter(candidate -> !candidate.isDeleted())
                    .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
            if (!Objects.equals(folder.getOwner().getId(), userId)) {
                throw new FolderException(FolderError.ACCESS_DENIED);
            }

            String targetName = NameValidator.normalize(rawName);
            if (targetName.equals(folder.getName())) {
                operationLogService.recordSuccess(context);
                return toFolderResponse(folder);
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
            int prefixLength = oldPrefix.codePointCount(0, oldPrefix.length());
            List<FolderEntity> descendants = folderRepository.findByOwner_IdAndFullPathStartingWith(
                    userId,
                    oldPrefix
            );
            folderRepository.replacePathPrefix(
                    userId,
                    oldPrefix,
                    newPath + "/",
                    prefixLength,
                    prefixLength + 1
            );

            folder.rename(targetName, newPath, clock.now());
            folderRepository.saveAndFlush(folder);

            cacheInvalidator.evictAfterCommit(FolderService.cacheKey(userId, folderId));
            for (FolderEntity descendant : descendants) {
                cacheInvalidator.evictAfterCommit(
                        FolderService.cacheKey(userId, descendant.getId())
                );
            }
            cacheInvalidator.evictAfterCommit(FolderService.cacheKey(userId, parentId));
            operationLogService.recordSuccess(context);
            return toFolderResponse(folder);
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
    }

    private List<FileFolderLinkEntity> orderedLinks(UUID fileId) {
        return fileFolderLinkRepository.findByFile_Id(fileId).stream()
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

    private static FolderItemResponse toFolderResponse(FolderEntity folder) {
        return new FolderItemResponse(
                folder.getId(),
                folder.getName(),
                folder.getFullPath(),
                folder.getParent() == null ? null : folder.getParent().getId(),
                folder.getCreatedAt(),
                folder.getUpdatedAt()
        );
    }
}
