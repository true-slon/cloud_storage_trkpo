package ru.trkpo.cloudstorage.application.trash;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.trkpo.cloudstorage.application.download.ArchiveReads;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.storage.CleanupStorage;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PendingStorageCleanupTaskTest {

    @Test
    void reschedulesFailedKeyAndContinuesCleaningOtherKeys() {
        var jdbc = mock(JdbcTemplate.class);
        var storage = mock(StoragePort.class);
        var now = Instant.parse("2026-12-16T12:00:00Z");
        when(jdbc.queryForList(anyString(), eq(String.class), eq(Timestamp.from(now))))
                .thenReturn(List.of("original", "preview"));
        doThrow(new StoragePortException("Temporary failure")).when(storage).delete("original");

        new PendingStorageCleanupTask(new CleanupStorage(jdbc), storage, new ArchiveReads()).run(now);

        verify(jdbc).update(anyString(), eq(Timestamp.from(now.plusSeconds(300))), eq("original"));
        verify(jdbc, never()).update("DELETE FROM pending_storage_cleanup WHERE object_key = ?", "original");
        verify(jdbc).update("DELETE FROM pending_storage_cleanup WHERE object_key = ?", "preview");
    }
}
