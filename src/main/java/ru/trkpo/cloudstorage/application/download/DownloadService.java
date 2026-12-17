package ru.trkpo.cloudstorage.application.download;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class DownloadService {

    private final FileRepository fileRepository;
    private final FolderRepository folderRepository;
    private final StoragePort storagePort;

    public DownloadService(
            FileRepository fileRepository,
            FolderRepository folderRepository,
            StoragePort storagePort
    ) {
        this.fileRepository = fileRepository;
        this.folderRepository = folderRepository;
        this.storagePort = storagePort;
    }

    public record SingleFile(String name, long size, InputStream content) {
    }

    /** storageKey == null означает папку внутри архива. */
    public record ArchiveEntry(String path, String storageKey) {
    }

    @Transactional(readOnly = true)
    public SingleFile openFile(UUID userId, UUID fileId) {
        FileEntity file = requireFile(userId, fileId);
        return new SingleFile(file.getName(), file.getSizeBytes(), retrieve(file.getStorageObjectKey()));
    }

    @Transactional(readOnly = true)
    public List<ArchiveEntry> planArchive(UUID userId, List<UUID> fileIds, List<UUID> folderIds) {
        if (fileIds.isEmpty() && folderIds.isEmpty()) {
            throw new DownloadException(400, "EMPTY_SELECTION", "Не выбраны объекты для скачивания");
        }
        List<ArchiveEntry> entries = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        for (UUID fileId : new HashSet<>(fileIds)) {
            FileEntity file = requireFile(userId, fileId);
            entries.add(new ArchiveEntry(unique(file.getName(), usedNames), file.getStorageObjectKey()));
        }
        for (UUID folderId : new HashSet<>(folderIds)) {
            FolderEntity root = folderRepository.findByIdAndOwner_Id(folderId, userId)
                    .filter(folder -> !folder.isDeleted())
                    .orElseThrow(() -> new DownloadException(404, "FOLDER_NOT_FOUND", "Папка не найдена"));
            addFolder(userId, root, unique(root.getName(), usedNames), entries);
        }
        return entries;
    }

    private void addFolder(UUID userId, FolderEntity root, String rootName, List<ArchiveEntry> entries) {
        List<FolderEntity> folders = new ArrayList<>();
        folders.add(root);
        folderRepository.findByOwner_IdAndFullPathStartingWith(userId, root.getFullPath() + "/").stream()
                .filter(folder -> !folder.isDeleted())
                .forEach(folders::add);
        for (FolderEntity folder : folders) {
            String prefix = rootName + folder.getFullPath().substring(root.getFullPath().length()) + "/";
            entries.add(new ArchiveEntry(prefix, null));
            for (FileEntity file : fileRepository.findActiveInFolder(userId, folder.getId())) {
                entries.add(new ArchiveEntry(prefix + file.getName(), file.getStorageObjectKey()));
            }
        }
    }

    /** Пишет архив прямо в поток ответа, не накапливая его в памяти. */
    public void writeArchive(List<ArchiveEntry> entries, OutputStream output) throws IOException {
        // Поток не закрывается при ошибке: иначе неполный архив выглядел бы целым.
        ZipOutputStream zip = new ZipOutputStream(output);
        for (ArchiveEntry entry : entries) {
            zip.putNextEntry(new ZipEntry(entry.path()));
            if (entry.storageKey() != null) {
                try (InputStream content = retrieve(entry.storageKey())) {
                    content.transferTo(zip);
                }
            }
            zip.closeEntry();
        }
        zip.finish();
    }

    private FileEntity requireFile(UUID userId, UUID fileId) {
        return fileRepository.findByIdAndOwner_IdAndDeletedFalse(fileId, userId)
                .orElseThrow(() -> new DownloadException(404, "FILE_NOT_FOUND", "Файл не найден"));
    }

    private InputStream retrieve(String storageKey) {
        try {
            return storagePort.retrieve(storageKey);
        } catch (StoragePortException exception) {
            throw new DownloadException(503, "STORAGE_UNAVAILABLE", "Хранилище временно недоступно");
        }
    }

    private static String unique(String name, Set<String> used) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        String candidate = name;
        for (int index = 1; !used.add(candidate.toLowerCase()); index++) {
            candidate = base + " (" + index + ")" + extension;
        }
        return candidate;
    }
}
