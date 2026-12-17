package ru.trkpo.cloudstorage.application.filesystem;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.time.Duration;
import java.util.UUID;

@Service
public class FolderService {

    private static final Duration LISTING_CACHE_TTL = Duration.ofMinutes(5);
    private static final String FOLDER_NAME_CONSTRAINT = "ux_folders_root_name";
    private static final String CHILD_FOLDER_NAME_CONSTRAINT = "ux_folders_child_name";

    private final FolderRepository folderRepository;
    private final FileRepository fileRepository;
    private final UserRepository userRepository;
    private final CachePort cachePort;
    private final CacheInvalidator cacheInvalidator;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final ObjectMapper objectMapper;
    private final OperationLogService operationLogService;

    public FolderService(
            FolderRepository folderRepository,
            FileRepository fileRepository,
            UserRepository userRepository,
            CachePort cachePort,
            CacheInvalidator cacheInvalidator,
            IdGeneratorPort idGenerator,
            ClockPort clock,
            ObjectMapper objectMapper,
            OperationLogService operationLogService
    ) {
        this.folderRepository = folderRepository;
        this.fileRepository = fileRepository;
        this.userRepository = userRepository;
        this.cachePort = cachePort;
        this.cacheInvalidator = cacheInvalidator;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.objectMapper = objectMapper;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public FolderListingResponse list(UUID userId, UUID parentId, String ipAddress) {
        var context = new OperationContext(userId, "FOLDER_LIST", "FOLDER", parentId, ipAddress);
        try {
            if (parentId != null) {
                requireOwnedFolder(parentId, userId);
            }
            String key = cacheKey(userId, parentId);
            var cached = cachePort.get(key);
            FolderListingResponse response = cached
                    .map(this::decode)
                    .orElseGet(() -> loadListing(userId, parentId));
            if (cached.isEmpty()) {
                cachePort.put(key, encode(response), LISTING_CACHE_TTL);
            }
            operationLogService.recordSuccess(context);
            return response;
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
    }

    @Transactional
    public FolderItemResponse create(CreateFolderCommand command) {
        userRepository.lockOwner(command.userId());
        var context = new OperationContext(command.userId(), "FOLDER_CREATE", "FOLDER", null, command.ipAddress());
        try {
            String name = validateName(command.folderName());
            FolderEntity parent = command.parentFolderId() == null
                    ? null
                    : requireOwnedFolder(command.parentFolderId(), command.userId());
            if (hasNameConflict(command.userId(), parent, name)) {
                throw new FolderException(FolderError.NAME_CONFLICT);
            }

            var now = clock.now();
            var folder = new FolderEntity(
                    idGenerator.nextId(),
                    userRepository.getReferenceById(command.userId()),
                    parent,
                    name,
                    fullPath(parent, name),
                    0,
                    now,
                    now
            );
            try {
                folderRepository.saveAndFlush(folder);
            } catch (DataIntegrityViolationException exception) {
                if (!isFolderNameConstraintViolation(exception)) {
                    throw exception;
                }
                throw new FolderException(FolderError.NAME_CONFLICT);
            }

            operationLogService.recordSuccess(new OperationContext(
                    command.userId(),
                    "FOLDER_CREATE",
                    "FOLDER",
                    folder.getId(),
                    command.ipAddress()
            ));
            cacheInvalidator.evictAfterCommit(cacheKey(command.userId(), command.parentFolderId()));
            return toFolderResponse(folder);
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
    }

    public static String cacheKey(UUID userId, UUID parentId) {
        return "folder:list:" + userId + ":" + (parentId == null ? "root" : parentId);
    }

    private FolderListingResponse loadListing(UUID userId, UUID parentId) {
        FolderEntity parent = parentId == null ? null : requireOwnedFolder(parentId, userId);
        String parentPath = parent == null ? "" : parent.getFullPath();
        var folders = parentId == null
                ? folderRepository.findByOwner_IdAndParentIsNullAndDeletedFalseOrderByNameAsc(userId)
                : folderRepository.findByOwner_IdAndParent_IdAndDeletedFalseOrderByNameAsc(
                        userId,
                        parentId
                );
        var files = fileRepository.findVisibleInFolder(userId, parentId).stream()
                .map(file -> FileItemResponse.from(file, parentId, parentPath))
                .toList();
        var folderItems = folders.stream().map(FolderService::toFolderResponse).toList();
        return new FolderListingResponse(folderItems, files, folderItems.size(), files.size());
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId) {
        var folder = folderRepository.findById(folderId)
                .orElseThrow(() -> new FolderException(FolderError.TARGET_FOLDER_NOT_FOUND));
        if (!folder.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }
        if (folder.isDeleted()) {
            throw new FolderException(FolderError.TARGET_FOLDER_NOT_FOUND);
        }
        return folder;
    }

    private boolean hasNameConflict(UUID userId, FolderEntity parent, String name) {
        UUID parentId = parent == null ? null : parent.getId();
        return folderRepository.existsSiblingNamed(userId, parentId, name)
                || (parent == null
                ? fileRepository.existsAtRootWithName(userId, name)
                : fileRepository.existsInFolderWithName(userId, parentId, name));
    }

    private static String validateName(String input) {
        if (input == null || input.isBlank()) {
            throw new FolderException(FolderError.NAME_EMPTY);
        }
        String name = input.strip();
        if (name.codePointCount(0, name.length()) > 255) {
            throw new FolderException(FolderError.NAME_TOO_LONG);
        }
        boolean valid = name.codePoints().allMatch(codePoint ->
                Character.isLetterOrDigit(codePoint)
                        || codePoint == ' '
                        || codePoint == '-'
                        || codePoint == '_'
        );
        if (!valid) {
            throw new FolderException(FolderError.NAME_INVALID_CHARACTER);
        }
        return name;
    }

    private static String fullPath(FolderEntity parent, String name) {
        return parent == null ? "/" + name : parent.getFullPath() + "/" + name;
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

    private String encode(FolderListingResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize folder listing", exception);
        }
    }

    private FolderListingResponse decode(String value) {
        try {
            return objectMapper.readValue(value, FolderListingResponse.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid folder listing cache entry", exception);
        }
    }

    private static boolean isFolderNameConstraintViolation(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                if (FOLDER_NAME_CONSTRAINT.equalsIgnoreCase(name)
                        || CHILD_FOLDER_NAME_CONSTRAINT.equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
