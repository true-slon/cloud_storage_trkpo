package ru.trkpo.cloudstorage.application.preview;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.trkpo.cloudstorage.application.port.MediaConversionException;
import ru.trkpo.cloudstorage.application.port.MediaConverter;
import ru.trkpo.cloudstorage.application.port.MediaFormat;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FilePreviewGenerationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(FilePreviewGenerationService.class);

    private final FileStorage fileStorage;
    private final StoragePort storagePort;
    private final MediaConverter mediaConverter;
    private final FolderListingStorage listings;

    public void generate(UUID fileId, String storageKey) {
        FileEntity file = fileStorage.find(fileId).orElse(null);
        if (file == null || !file.getStorageObjectKey().equals(storageKey)) {
            LOGGER.info("Skipping preview generation for a superseded version of file {}", fileId);
            return;
        }

        MediaFormat format = previewFormat(file.getMimeType());
        if (format == null) {
            updateStatus(file, FilePreviewStatus.UNSUPPORTED, null);
            return;
        }

        Path previewPath = null;
        String previewKey = PreviewStorageKeys.forFile(file, format.extension());
        try {
            previewPath = Files.createTempFile("cloud-storage-preview-", "." + format.extension());
            try (InputStream source = storagePort.retrieve(file.getStorageObjectKey());
                 OutputStream target = Files.newOutputStream(previewPath)) {
                mediaConverter.convert(source, target, format);
            }

            long previewSize = Files.size(previewPath);
            if (previewSize == 0) {
                throw new MediaConversionException("Media converter produced an empty preview");
            }

            try (InputStream preview = Files.newInputStream(previewPath)) {
                storagePort.store(previewKey, preview, previewSize, contentType(format));
            }
        } catch (IOException | MediaConversionException | StoragePortException exception) {
            updateStatus(file, FilePreviewStatus.FAILED, null);
            LOGGER.error("Preview generation failed for file {}", fileId, exception);
            return;
        } finally {
            deleteTemporaryFile(previewPath);
        }
        // A failure while invalidating listings must not delete an already published preview.
        updateStatus(file, FilePreviewStatus.READY, previewKey);
    }

    private void updateStatus(FileEntity file, FilePreviewStatus status, String storageKey) {
        int updatedRows = fileStorage.updatePreviewStatus(
                file.getId(), file.getStorageObjectKey(), status, storageKey
        );
        if (updatedRows == 0) {
            if (storageKey != null) {
                storagePort.delete(storageKey);
            }
            LOGGER.info("Skipped preview status update for a superseded version of file {}", file.getId());
            return;
        }
        var folderLinks = fileStorage.locations(file.getId());
        if (folderLinks.isEmpty()) {
            listings.invalidate(file.getOwner().getId(), null);
            return;
        }
        folderLinks.forEach(link -> listings.invalidate(file.getOwner().getId(), link.getFolder().getId()));
    }

    private static MediaFormat previewFormat(String mimeType) {
        if (mimeType.startsWith("image/")) {
            return MediaFormat.WEBP;
        }
        if (mimeType.startsWith("video/")) {
            return MediaFormat.WEBM;
        }
        return null;
    }

    private static String contentType(MediaFormat format) {
        return switch (format) {
            case WEBP -> "image/webp";
            case WEBM -> "video/webm";
            default -> throw new IllegalArgumentException("Unsupported preview format: " + format);
        };
    }

    private static void deleteTemporaryFile(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            LOGGER.warn("Could not remove temporary preview file {}", path, exception);
        }
    }
}
