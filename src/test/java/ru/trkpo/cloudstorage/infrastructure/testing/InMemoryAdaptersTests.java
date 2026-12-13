package ru.trkpo.cloudstorage.infrastructure.testing;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.port.MediaFormat;
import ru.trkpo.cloudstorage.application.port.StoragePortException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryAdaptersTests {

    @Test
    void storageAdapterStoresAndRetrievesContent() throws Exception {
        var storage = new InMemoryStorageAdapter();
        byte[] content = "sample".getBytes(StandardCharsets.UTF_8);

        storage.store("object-1", new ByteArrayInputStream(content), content.length, "text/plain");

        assertThat(storage.exists("object-1")).isTrue();
        try (var retrieved = storage.retrieve("object-1")) {
            assertThat(retrieved.readAllBytes()).isEqualTo(content);
        }
    }

    @Test
    void cacheAdapterExpiresValuesUsingInjectedClock() {
        var clock = new FixedClockAdapter(Instant.parse("2026-01-01T00:00:00Z"));
        var cache = new InMemoryCacheAdapter(clock);
        cache.put("key", "value", Duration.ofMinutes(5));

        assertThat(cache.get("key")).contains("value");
        clock.advance(Duration.ofMinutes(5));
        assertThat(cache.get("key")).isEmpty();
    }

    @Test
    void idGeneratorProducesDeterministicDistinctIds() {
        var generator = new SequenceIdGenerator();

        assertThat(generator.nextId()).isNotEqualTo(generator.nextId());
    }

    @Test
    void passthroughConverterCopiesContent() {
        var converter = new PassthroughMediaConverter();
        var target = new ByteArrayOutputStream();

        converter.convert(
                new ByteArrayInputStream("media".getBytes(StandardCharsets.UTF_8)),
                target,
                MediaFormat.WEBM
        );

        assertThat(target.toString(StandardCharsets.UTF_8)).isEqualTo("media");
    }

    @Test
    void storageAdapterFailsExplicitlyForMissingObjects() {
        var storage = new InMemoryStorageAdapter();

        assertThatThrownBy(() -> storage.retrieve("missing"))
                .isInstanceOf(StoragePortException.class);
    }
}
