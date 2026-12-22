package ru.trkpo.cloudstorage.application.trash;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.preview.PreviewStorageKeys;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

@Component
public class StorageCleanupQueue {

    private final JdbcTemplate jdbc;

    public StorageCleanupQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueueFileContent(FileEntity file) {
        String imageKey = PreviewStorageKeys.forFile(file, "webp");
        String videoKey = PreviewStorageKeys.forFile(file, "webm");
        enqueue(file.getStorageObjectKey());
        enqueue(imageKey);
        enqueue(videoKey);

        String storedPreviewKey = file.getPreviewStorageKey();
        if (storedPreviewKey != null && !storedPreviewKey.equals(imageKey) && !storedPreviewKey.equals(videoKey)) {
            enqueue(storedPreviewKey);
        }
    }

    private void enqueue(String key) {
        jdbc.update("""
                INSERT INTO pending_storage_cleanup (object_key, next_attempt_at)
                VALUES (?, CURRENT_TIMESTAMP)
                ON CONFLICT (object_key) DO NOTHING
                """, key);
    }
}
