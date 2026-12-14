package ru.trkpo.cloudstorage.application.preview;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;

import java.util.UUID;
import java.util.Locale;

@Service
public class PreviewContentService {

    private final FileRepository fileRepository;
    private final StoragePort storagePort;

    public PreviewContentService(FileRepository fileRepository, StoragePort storagePort) {
        this.fileRepository = fileRepository;
        this.storagePort = storagePort;
    }

    @Transactional(readOnly = true)
    public PreviewContent open(UUID userId, UUID fileId) {
        FileEntity file = fileRepository.findByIdAndOwner_IdAndDeletedFalse(fileId, userId)
                .orElseThrow(() -> new PreviewException(PreviewError.FILE_NOT_FOUND));
        String mimeType = file.getMimeType().toLowerCase(Locale.ROOT);

        String contentType;
        String storageKey;
        long contentLength;
        if (mimeType.startsWith("image/")) {
            if (file.getPreviewStatus() != FilePreviewStatus.READY
                    || file.getPreviewStorageKey() == null) {
                throw new PreviewException(PreviewError.PREVIEW_NOT_READY);
            }
            contentType = "image/webp";
            storageKey = file.getPreviewStorageKey();
            contentLength = -1;
        } else if ("application/pdf".equals(mimeType)) {
            contentType = "application/pdf";
            storageKey = file.getStorageObjectKey();
            contentLength = file.getSizeBytes();
        } else if ("text/plain".equals(mimeType)) {
            contentType = "text/plain; charset=UTF-8";
            storageKey = file.getStorageObjectKey();
            contentLength = file.getSizeBytes();
        } else {
            throw new PreviewException(PreviewError.UNSUPPORTED_TYPE);
        }

        try {
            return new PreviewContent(
                    storagePort.retrieve(storageKey),
                    contentType,
                    file.getName(),
                    contentLength
            );
        } catch (StoragePortException exception) {
            throw new PreviewException(PreviewError.STORAGE_UNAVAILABLE, exception);
        }
    }
}
