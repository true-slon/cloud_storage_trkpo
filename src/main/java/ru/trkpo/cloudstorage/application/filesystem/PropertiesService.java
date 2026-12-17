package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PropertiesService {

    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;

    public PropertiesService(
            FileRepository fileRepository,
            FolderRepository folderRepository,
            FileFolderLinkRepository fileFolderLinkRepository
    ) {
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
    }

    @Transactional(readOnly = true)
    public PropertiesDTOs.ObjectProperties fileProperties(UUID userId, UUID fileId) {
        FileEntity file = fileRepository.findById(fileId)
                .filter(candidate -> !candidate.isDeleted())
                .orElseThrow(() -> new FolderException(FolderError.OBJECT_NOT_FOUND));
        if (!file.getOwner().getId().equals(userId)) {
            throw new FolderException(FolderError.ACCESS_DENIED);
        }

        String fullName = NameService.fullFileName(file);
        NameValidator.NameParts parts = NameValidator.splitFileName(fullName);
        FileFolderLinkEntity link = fileFolderLinkRepository.findByFile_Id(fileId).stream()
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
                FileCategory.fromMimeType(file.getMimeType()),
                file.getSizeBytes(),
                file.getCreatedAt(),
                file.getUpdatedAt(),
                fullPath
        );
    }

    @Transactional(readOnly = true)
    public PropertiesDTOs.ObjectProperties folderProperties(UUID userId, UUID folderId) {
        FolderEntity folder = folderRepository.findById(folderId)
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
                folderSize(userId, folder),
                folder.getCreatedAt(),
                folder.getUpdatedAt(),
                folder.getFullPath()
        );
    }

    private long folderSize(UUID userId, FolderEntity folder) {
        String path = folder.getFullPath();
        String prefix = path + "/";
        int length = prefix.codePointCount(0, prefix.length());

        List<FolderSizeCalculator.Node> nodes = new ArrayList<>();
        for (Object[] row : folderRepository.findSubtreeNodes(userId, path, prefix, length)) {
            nodes.add(new FolderSizeCalculator.Node(
                    (UUID) row[0],
                    (UUID) row[1],
                    false
            ));
        }

        Map<UUID, Long> bytesByFolder = new HashMap<>();
        for (Object[] row : fileRepository.sumSizeByFolderInSubtree(userId, path, prefix, length)) {
            bytesByFolder.put(
                    (UUID) row[0],
                    ((Number) row[1]).longValue()
            );
        }
        return FolderSizeCalculator.totalSize(folder.getId(), nodes, bytesByFolder);
    }

    private static String appendPath(String parentPath, String name) {
        return parentPath == null || parentPath.isBlank()
                ? "/" + name
                : parentPath + "/" + name;
    }
}
