package ru.trkpo.cloudstorage.infrastructure.storage;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.port.StoragePortException;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActiveStorageReadRegistryTest {

    @Test
    void deletionWaitsForActiveReadsAndRejectsNewReads() throws Exception {
        var registry = new ActiveStorageReadRegistry();
        InputStream activeRead = registry.open("object", () -> new ByteArrayInputStream(new byte[0]));
        var deletionRan = new AtomicBoolean();
        var executor = Executors.newSingleThreadExecutor();

        try {
            var deletion = executor.submit(() ->
                    registry.deleteWhenIdle("object", () -> deletionRan.set(true))
            );
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            boolean newReadsRejected = false;
            while (System.nanoTime() < deadline && !newReadsRejected) {
                try (var probe = registry.open(
                        "object",
                        () -> new ByteArrayInputStream(new byte[0])
                )) {
                    Thread.yield();
                } catch (StoragePortException exception) {
                    newReadsRejected = true;
                }
            }

            assertThat(newReadsRejected).isTrue();
            assertThat(deletion.isDone()).isFalse();

            activeRead.close();
            deletion.get(1, TimeUnit.SECONDS);
            assertThat(deletionRan).isTrue();
        } finally {
            activeRead.close();
            executor.shutdownNow();
        }
    }

    @Test
    void failedReadDoesNotPreventLaterDeletion() {
        var registry = new ActiveStorageReadRegistry();

        assertThatThrownBy(() -> registry.open("missing", () -> {
            throw new StoragePortException("Object does not exist");
        })).isInstanceOf(StoragePortException.class);

        var deletionRan = new AtomicBoolean();
        registry.deleteWhenIdle("missing", () -> deletionRan.set(true));

        assertThat(deletionRan).isTrue();
    }
}
