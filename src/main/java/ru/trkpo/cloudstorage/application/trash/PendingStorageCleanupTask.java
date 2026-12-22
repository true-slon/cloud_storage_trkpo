package ru.trkpo.cloudstorage.application.trash;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.download.ArchiveReads;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.scheduler.ScheduledTask;
import ru.trkpo.cloudstorage.application.storage.CleanupStorage;

import java.time.Duration;
import java.time.Instant;

@Component
@RequiredArgsConstructor
public class PendingStorageCleanupTask implements ScheduledTask {

    private static final Logger LOGGER = LoggerFactory.getLogger(PendingStorageCleanupTask.class);
    private static final Duration RETRY_DELAY = Duration.ofMinutes(5);

    private final CleanupStorage cleanup;
    private final StoragePort storage;
    private final ArchiveReads archiveReads;

    @Override
    public void run(Instant currentTime) {
        for (String key : cleanup.dueAt(currentTime)) {
            if (archiveReads.contains(key)) {
                cleanup.reschedule(key, currentTime.plusSeconds(60));
                continue;
            }
            try {
                storage.delete(key);
                cleanup.complete(key);
            } catch (StoragePortException exception) {
                LOGGER.warn("Could not remove storage object {}, will retry", key, exception);
                cleanup.reschedule(key, currentTime.plus(RETRY_DELAY));
            }
        }
    }
}
