package ru.trkpo.cloudstorage.application.trash;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.preview.PreviewStorageKeys;
import ru.trkpo.cloudstorage.application.storage.CleanupStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

@Component
@RequiredArgsConstructor
public class StorageCleanupQueue {

    private final CleanupStorage cleanup;

    public void enqueueFileContent(FileEntity file) {
        String imageKey = PreviewStorageKeys.forFile(file, "webp");
        String videoKey = PreviewStorageKeys.forFile(file, "webm");
        cleanup.enqueue(file.getStorageObjectKey());
        cleanup.enqueue(imageKey);
        cleanup.enqueue(videoKey);

        String storedPreviewKey = file.getPreviewStorageKey();
        if (storedPreviewKey != null && !storedPreviewKey.equals(imageKey) && !storedPreviewKey.equals(videoKey)) {
            cleanup.enqueue(storedPreviewKey);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void enqueueAfterRollback(String key) {
        cleanup.enqueue(key);
    }
}
