package ru.trkpo.cloudstorage.application.storage;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.CachePortException;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StorageCacheTest {

    private static final String KEY = "listing";
    private static final Duration TTL = Duration.ofMinutes(5);
    private final CachePort port = mock(CachePort.class);
    private final StorageCache cache = new StorageCache(port);
    private final CachePortException offline = new CachePortException("offline", null);
    @SuppressWarnings("unchecked")
    private final Supplier<String> database = mock(Supplier.class);

    @Test
    void failedReadFallsBackToDatabase() {
        when(port.get(KEY)).thenThrow(offline);
        when(database.get()).thenReturn("current");
        assertThat(read()).isEqualTo("current");
        verify(database).get();
    }

    @Test
    void failedReservationDoesNotPreventLoading() {
        when(port.beginFill(KEY, TTL)).thenThrow(offline);
        when(database.get()).thenReturn("current");
        assertThat(read()).isEqualTo("current");
        verify(database).get();
    }

    @Test
    void failedPublishReturnsTheAlreadyLoadedResult() {
        when(port.beginFill(KEY, TTL)).thenReturn(value -> { throw offline; });
        when(database.get()).thenReturn("first", "second");
        assertThat(read()).isEqualTo("first");
        verify(database).get();
    }

    @Test
    void failedEvictionCannotFailACommittedWrite() {
        doThrow(offline).when(port).evict(KEY);
        cache.evictAfterCommit(KEY);
        verify(port).evict(KEY);
    }

    @Test
    void offlineModeSkipsEncodingAndDoesNotMaskDatabaseErrors() {
        when(port.beginFill(KEY, TTL)).thenReturn(CachePort.Fill.SKIP);
        when(database.get()).thenReturn("current").thenThrow(new IllegalStateException("database"));
        assertThat(cache.getOrLoad(KEY, database, value -> value, value -> {
            throw new AssertionError("offline response must not be encoded");
        })).isEqualTo("current");
        assertThatThrownBy(this::read).isInstanceOf(IllegalStateException.class).hasMessage("database");
    }

    @Test
    void cacheHitStillEnforcesAccessChecks() {
        when(port.get(KEY)).thenReturn(Optional.of("secret"));
        assertThatThrownBy(() -> cache.getOrLoad(KEY, database, value -> {
            throw new IllegalArgumentException("denied");
        }, value -> value)).hasMessage("denied");
        verifyNoInteractions(database);
    }

    private String read() {
        return cache.getOrLoad(KEY, database, value -> value, value -> value);
    }
}
