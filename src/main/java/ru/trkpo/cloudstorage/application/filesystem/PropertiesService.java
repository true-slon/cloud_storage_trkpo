package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.util.Comparator;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PropertiesService {

    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;

    @Transactional(readOnly = true)
    public PropertiesDTOs.ObjectProperties fileProperties(UUID userId, UUID fileId) {
        FileEntity file = fileStorage.find(fileId)
                .filter(candidate -> !candidate.isDeleted())
                .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
        if (!file.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }

        String fullName = NameService.fullFileName(file);
        NameValidator.NameParts parts = NameValidator.splitFileName(fullName);
        FileFolderLinkEntity link = fileStorage.locations(fileId).stream()
                .min(Comparator.comparing(candidate ->
                        candidate.getFolder().getFullPath()))
                .orElse(null);
        String fullPath = link == null
                ? "/" + fullName
                : appendPath(link.getFolder().getFullPath(), fullName);

        return new PropertiesDTOs.ObjectProperties(
                ObjectType.FILE,
                file.getId(),
                fullName,
                parts.extension(),
                file.getMimeType(),
                FileCategory.fromMimeType(new FileTypeDetector().detectByName(fullName)),
                file.getSizeBytes(),
                file.getCreatedAt(),
                file.getUpdatedAt(),
                fullPath
        );
    }

    @Transactional(readOnly = true)
    public PropertiesDTOs.ObjectProperties folderProperties(UUID userId, UUID folderId) {
        FolderEntity folder = folderStorage.find(folderId)
                .filter(candidate -> !candidate.isDeleted())
                .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
        if (!folder.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }

        return new PropertiesDTOs.ObjectProperties(
                ObjectType.FOLDER,
                folder.getId(),
                folder.getName(),
                null,
                null,
                null,
                folderStorage.size(userId, folder),
                folder.getCreatedAt(),
                folder.getUpdatedAt(),
                folder.getFullPath()
        );
    }

    private static String appendPath(String parentPath, String name) {
        return parentPath == null || parentPath.isBlank()
                ? "/" + name
                : parentPath + "/" + name;
    }
}
