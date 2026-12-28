package ru.trkpo.cloudstorage.application.download;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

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
@RequiredArgsConstructor
public class DownloadService {

    private static final long ARCHIVE_LIMIT = 4L * 1024 * 1024 * 1024;
    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final StoragePort storagePort;
    private final UserStorage userStorage;
    private final ArchiveReads archiveReads;

    public sealed interface Download permits SingleFile, ArchiveReads.Archive {
    }

    public record SingleFile(String name, long size, InputStream content) implements Download {
    }

    /** storageKey == null означает папку внутри архива. */
    public record ArchiveEntry(String path, String storageKey, long size) {
    }

    @Transactional
    public SingleFile openFile(UUID userId, UUID fileId) {
        userStorage.lockOwner(userId);
        return openFileLocked(userId, fileId);
    }

    SingleFile openFileLocked(UUID userId, UUID fileId) {
        FileEntity file = requireFile(userId, fileId, false);
        return new SingleFile(file.getName(), file.getSizeBytes(), retrieve(file.getStorageObjectKey()));
    }

    @Transactional
    public ArchiveReads.Archive planArchive(UUID userId, List<UUID> fileIds, List<UUID> folderIds) {
        if (fileIds.isEmpty() && folderIds.isEmpty()) {
            throw new DownloadException(400, "EMPTY_SELECTION", "Не выбраны объекты для скачивания");
        }
        if (fileIds.stream().anyMatch(java.util.Objects::isNull) || folderIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new DownloadException(400, "INVALID_REQUEST", "Некорректный запрос");
        }
        // All mutations lock the same owner. Release the lock before writing the HTTP body.
        userStorage.lockOwner(userId);
        return planArchiveLocked(userId, fileIds, folderIds);
    }

    ArchiveReads.Archive planArchiveLocked(UUID userId, List<UUID> fileIds, List<UUID> folderIds) {
        boolean multiple = fileIds.size() + folderIds.size() > 1;
        List<ArchiveEntry> entries = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        for (UUID fileId : new HashSet<>(fileIds)) {
            FileEntity file = requireFile(userId, fileId, multiple);
            entries.add(new ArchiveEntry(unique(file.getName(), usedNames), file.getStorageObjectKey(), file.getSizeBytes()));
        }
        for (UUID folderId : new HashSet<>(folderIds)) {
            FolderEntity root = folderStorage.findOwned(folderId, userId)
                    .filter(folder -> !folder.isDeleted())
                    .orElseThrow(() -> missing(multiple));
            addFolder(userId, root, unique(root.getName(), usedNames), entries);
        }
        long remaining = ARCHIVE_LIMIT;
        for (var entry : entries) {
            if (entry.size() > remaining) {
                throw new DownloadException(413, "ARCHIVE_TOO_LARGE",
                        "Размер архива превышает 4 ГБ. Скачайте выбранные объекты частями не более 4 ГБ каждая");
            }
            remaining -= entry.size();
        }
        return archiveReads.retain(entries);
    }

    private void addFolder(UUID userId, FolderEntity root, String rootName, List<ArchiveEntry> entries) {
        List<FolderEntity> folders = new ArrayList<>();
        folders.add(root);
        folderStorage.descendants(userId, root.getFullPath() + "/").stream()
                .filter(folder -> !folder.isDeleted())
                .forEach(folders::add);
        for (FolderEntity folder : folders) {
            String prefix = rootName + folder.getFullPath().substring(root.getFullPath().length()) + "/";
            entries.add(new ArchiveEntry(prefix, null, 0));
            for (FileEntity file : fileStorage.activeIn(userId, folder.getId())) {
                entries.add(new ArchiveEntry(prefix + file.getName(), file.getStorageObjectKey(), file.getSizeBytes()));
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

    private static DownloadException missing(boolean multiple) {
        return multiple
                ? new DownloadException(404, "SELECTION_CHANGED",
                        "Часть выбранных объектов удалена. Обновите список и повторите скачивание")
                : new DownloadException(404, "OBJECT_NOT_FOUND", "Объект не найден. Возможно, он был удалён");
    }

    private FileEntity requireFile(UUID userId, UUID fileId, boolean multiple) {
        return fileStorage.findActive(fileId, userId)
                .orElseThrow(() -> missing(multiple));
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
