package ru.trkpo.cloudstorage.application.trash;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpiredTrashCleanupTaskTest {

    private static final Instant CURRENT_TIME = Instant.parse("2026-03-01T12:00:00Z");

    @Mock
    private TrashEntryRepository trashEntryRepository;
    @Mock
    private TrashHardDeleteService trashHardDeleteService;
    @Mock
    private OperationLogService operationLogService;

    private ExpiredTrashCleanupTask task;

    @BeforeEach
    void setUp() {
        task = new ExpiredTrashCleanupTask(
                new TrashStorage(trashEntryRepository),
                trashHardDeleteService,
                operationLogService
        );
    }

    @Test
    void purgesExpiredEntriesByOwnerAndContinuesAfterOneOwnerFails() {
        UUID failedOwnerId = UUID.randomUUID();
        UUID nextOwnerId = UUID.randomUUID();
        UUID firstEntryId = UUID.randomUUID();
        UUID secondEntryId = UUID.randomUUID();
        UUID thirdEntryId = UUID.randomUUID();
        var storageFailure = new TrashException(TrashError.STORAGE_UNAVAILABLE);
        when(trashEntryRepository
                .findByAutoDeleteAtLessThanEqualOrderByAutoDeleteAtAsc(CURRENT_TIME))
                .thenReturn(List.of(
                        entry(firstEntryId, failedOwnerId),
                        entry(secondEntryId, failedOwnerId),
                        entry(thirdEntryId, nextOwnerId)
                ));
        doThrow(storageFailure).when(trashHardDeleteService)
                .deleteExpiredEntries(failedOwnerId, List.of(firstEntryId, secondEntryId));

        task.run(CURRENT_TIME);

        verify(trashEntryRepository)
                .findByAutoDeleteAtLessThanEqualOrderByAutoDeleteAtAsc(CURRENT_TIME);
        verify(trashHardDeleteService)
                .deleteExpiredEntries(failedOwnerId, List.of(firstEntryId, secondEntryId));
        verify(trashHardDeleteService).deleteExpiredEntries(nextOwnerId, List.of(thirdEntryId));
        verify(operationLogService).recordFailure(
                new OperationContext(failedOwnerId, "TRASH_PURGE", "TRASH", null, null),
                TrashError.STORAGE_UNAVAILABLE.detail()
        );
    }

    @Test
    void doesNothingWhenNoEntriesHaveExpired() {
        when(trashEntryRepository
                .findByAutoDeleteAtLessThanEqualOrderByAutoDeleteAtAsc(CURRENT_TIME))
                .thenReturn(List.of());

        task.run(CURRENT_TIME);

        verifyNoInteractions(trashHardDeleteService, operationLogService);
    }

    private static TrashEntryEntity entry(UUID entryId, UUID ownerId) {
        var now = Instant.parse("2026-02-01T12:00:00Z");
        var owner = new UserEntity(
                ownerId,
                "trash@example.com",
                "encoded-password",
                "Trash User",
                1_000,
                now
        );
        var file = new FileEntity(
                UUID.randomUUID(),
                owner,
                "file.txt",
                "text/plain",
                10,
                null,
                "objects/file",
                true,
                now,
                now
        );
        var entry = new TrashEntryEntity(owner, file, null, "/file.txt", now, now);
        ReflectionTestUtils.setField(entry, "id", entryId);
        return entry;
    }
}
