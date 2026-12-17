package ru.trkpo.cloudstorage.application.trash;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.scheduler.ScheduledTask;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

@Component
public class PendingStorageCleanupTask implements ScheduledTask {

    private static final Logger LOGGER = LoggerFactory.getLogger(PendingStorageCleanupTask.class);
    private static final Duration RETRY_DELAY = Duration.ofMinutes(5);

    private final JdbcTemplate jdbc;
    private final StoragePort storage;

    public PendingStorageCleanupTask(JdbcTemplate jdbc, StoragePort storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Override
    public void run(Instant currentTime) {
        var keys = jdbc.queryForList("""
                SELECT object_key FROM pending_storage_cleanup
                WHERE next_attempt_at <= ?
                ORDER BY next_attempt_at, object_key
                LIMIT 100
                """, String.class, Timestamp.from(currentTime));

        for (String key : keys) {
            try {
                storage.delete(key);
                jdbc.update("DELETE FROM pending_storage_cleanup WHERE object_key = ?", key);
            } catch (StoragePortException exception) {
                LOGGER.warn("Could not remove storage object {}, will retry", key, exception);
                jdbc.update("""
                        UPDATE pending_storage_cleanup SET next_attempt_at = ?
                        WHERE object_key = ?
                        """, Timestamp.from(currentTime.plus(RETRY_DELAY)), key);
            }
        }
    }
}
