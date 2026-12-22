package ru.trkpo.cloudstorage.application.trash;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.scheduler.ScheduledTask;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ExpiredTrashCleanupTask implements ScheduledTask {

    private static final Logger LOGGER = LoggerFactory.getLogger(ExpiredTrashCleanupTask.class);

    private final TrashStorage trashStorage;
    private final TrashHardDeleteService trashHardDeleteService;
    private final OperationLogService operationLogService;

    @Override
    public void run(Instant currentTime) {
        Map<UUID, List<UUID>> expiredEntriesByOwner = new LinkedHashMap<>();
        for (var entry : trashStorage.expiredAt(currentTime)) {
            expiredEntriesByOwner.computeIfAbsent(
                    entry.getOwner().getId(),
                    ignored -> new ArrayList<>()
            ).add(entry.getId());
        }

        expiredEntriesByOwner.forEach(this::purgeForOwner);
    }

    private void purgeForOwner(UUID userId, List<UUID> trashEntryIds) {
        try {
            trashHardDeleteService.deleteExpiredEntries(userId, trashEntryIds);
        } catch (TrashException exception) {
            LOGGER.error("Could not purge expired trash for user {}", userId, exception);
            operationLogService.recordFailure(
                    new OperationContext(userId, "TRASH_PURGE", "TRASH", null, null),
                    exception.getError().detail()
            );
        }
    }
}
