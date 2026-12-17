package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class NameService {

    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;

    public NameService(
            FileRepository fileRepository,
            FolderRepository folderRepository
    ) {
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
    }

    private record Sibling(ObjectType type, UUID id, String fullName) {
    }

    public static String fullFileName(FileEntity file) {
        return NameValidator.normalize(file.getName());
    }

    public String validate(String rawName, ObjectType type) {
        Optional<NameError> error = NameValidator.validate(
                rawName,
                type == ObjectType.FILE
        );
        if (error.isPresent()) {
            throw new FolderException(toFolderError(error.get()));
        }
        return NameValidator.normalize(rawName);
    }

    @Transactional(readOnly = true)
    public String validateAndAssertUnique(
            UUID userId,
            UUID parentFolderId,
            String rawName,
            ObjectType type,
            ObjectType excludeType,
            UUID excludeId
    ) {
        String name = validate(rawName, type);
        requireOwnedFolder(userId, parentFolderId);
        findConflict(
                loadSiblings(userId, parentFolderId),
                name,
                excludeType,
                excludeId
        ).ifPresent(sibling -> {
            throw new FolderException(FolderError.NAME_CONFLICT);
        });
        return name;
    }

    @Transactional(readOnly = true)
    public NameDTOs.CheckNameResponse checkName(
            UUID userId,
            UUID parentFolderId,
            String rawName,
            ObjectType type,
            ObjectType excludeType,
            UUID excludeId
    ) {
        requireOwnedFolder(userId, parentFolderId);

        String name = NameValidator.normalize(rawName);
        if (type == ObjectType.FILE && excludeType == ObjectType.FILE && excludeId != null) {
            FileEntity file = requireOwnedFile(userId, excludeId);
            name = withInheritedExtension(name, file.getName());
        }

        Optional<NameError> error = NameValidator.validate(name, type == ObjectType.FILE);
        if (error.isPresent()) {
            return new NameDTOs.CheckNameResponse(
                    name,
                    false,
                    error.get().code(),
                    false,
                    null
            );
        }

        Optional<Sibling> conflict = findConflict(
                loadSiblings(userId, parentFolderId),
                name,
                excludeType,
                excludeId
        );
        NameDTOs.ExistingObject existing = conflict
                .map(sibling -> new NameDTOs.ExistingObject(
                        sibling.type(),
                        sibling.id(),
                        sibling.fullName()
                ))
                .orElse(null);
        return new NameDTOs.CheckNameResponse(
                name,
                true,
                null,
                conflict.isPresent(),
                existing
        );
    }

    @Transactional(readOnly = true)
    public String generateCopyName(
            UUID userId,
            UUID folderId,
            String name,
            ObjectType type
    ) {
        requireOwnedFolder(userId, folderId);
        List<String> existing = loadSiblings(userId, folderId).stream()
                .map(Sibling::fullName)
                .toList();
        return UniqueNameGenerator.generate(
                name,
                type == ObjectType.FILE,
                existing
        );
    }

    private Optional<Sibling> findConflict(
            List<Sibling> siblings,
            String name,
            ObjectType excludeType,
            UUID excludeId
    ) {
        String key = NameValidator.comparisonKey(name);
        return siblings.stream()
                .filter(sibling -> !(sibling.type() == excludeType
                        && Objects.equals(sibling.id(), excludeId)))
                .filter(sibling -> NameValidator.comparisonKey(sibling.fullName()).equals(key))
                .findFirst();
    }

    private List<Sibling> loadSiblings(UUID userId, UUID parentFolderId) {
        List<FileEntity> files = parentFolderId == null
                ? fileRepository.findActiveInRoot(userId)
                : fileRepository.findActiveInFolder(userId, parentFolderId);
        List<FolderEntity> folders = parentFolderId == null
                ? folderRepository.findActiveInRoot(userId)
                : folderRepository.findActiveInFolder(userId, parentFolderId);

        List<Sibling> siblings = new ArrayList<>(files.size() + folders.size());
        for (FolderEntity folder : folders) {
            siblings.add(new Sibling(ObjectType.FOLDER, folder.getId(), folder.getName()));
        }
        for (FileEntity file : files) {
            siblings.add(new Sibling(ObjectType.FILE, file.getId(), fullFileName(file)));
        }
        return siblings;
    }

    private void requireOwnedFolder(UUID userId, UUID folderId) {
        if (folderId == null) {
            return;
        }
        FolderEntity folder = folderRepository.findById(folderId)
                .filter(candidate -> !candidate.isDeleted())
                .orElseThrow(() -> new FolderException(FolderError.TARGET_FOLDER_NOT_FOUND));
        if (!folder.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }
    }

    private FileEntity requireOwnedFile(UUID userId, UUID fileId) {
        FileEntity file = fileRepository.findById(fileId)
                .filter(candidate -> !candidate.isDeleted())
                .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
        if (!file.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }
        return file;
    }

    private static FolderError toFolderError(NameError error) {
        return switch (error) {
            case NAME_EMPTY -> FolderError.NAME_EMPTY;
            case NAME_TOO_LONG -> FolderError.NAME_TOO_LONG;
            case NAME_INVALID_CHARACTER -> FolderError.NAME_INVALID_CHARACTER;
        };
    }

    private static String withInheritedExtension(String newName, String existingFileName) {
        if (newName.isEmpty() || newName.indexOf('.') >= 0) {
            return newName;
        }
        int dot = existingFileName.lastIndexOf('.');
        if (dot <= 0 || dot == existingFileName.length() - 1) {
            return newName;
        }
        return NameValidator.withInheritedExtension(
                newName,
                existingFileName.substring(dot + 1)
        );
    }
}
