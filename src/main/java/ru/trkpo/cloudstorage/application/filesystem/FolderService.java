package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FolderService {

    private static final String FOLDER_NAME_CONSTRAINT = "ux_folders_root_name";
    private static final String CHILD_FOLDER_NAME_CONSTRAINT = "ux_folders_child_name";

    private final FolderStorage folderStorage;
    private final UserStorage userStorage;
    private final FolderListingStorage listings;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;

    @Transactional
    public FolderListingResponse list(UUID userId, UUID parentId, String ipAddress) {
        var context = new OperationContext(userId, "FOLDER_LIST", "FOLDER", parentId, ipAddress);
        try {
            var response = listings.list(userId, parentId);
            operationLogService.recordSuccess(context);
            return response;
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
    }

    @Transactional
    public FolderItemResponse create(CreateFolderCommand command) {
        userStorage.lockOwner(command.userId());
        var context = new OperationContext(command.userId(), "FOLDER_CREATE", "FOLDER", null, command.ipAddress());
        try {
            String name = validateName(command.folderName());
            FolderEntity parent = command.parentFolderId() == null
                    ? null
                    : folderStorage.requireVisible(command.parentFolderId(), command.userId());
            if (folderStorage.nameTaken(command.userId(), command.parentFolderId(), name)) {
                throw new FolderException(FolderError.NAME_CONFLICT);
            }

            var now = clock.now();
            var folder = new FolderEntity(
                    idGenerator.nextId(),
                    userStorage.reference(command.userId()),
                    parent,
                    name,
                    fullPath(parent, name),
                    0,
                    now,
                    now
            );
            try {
                folderStorage.save(folder);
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
            listings.invalidate(command.userId(), command.parentFolderId());
            return FolderItemResponse.from(folder);
        } catch (FolderException exception) {
            operationLogService.recordFailure(context, exception.getError().detail());
            throw exception;
        }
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
