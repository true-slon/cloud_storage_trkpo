package ru.trkpo.cloudstorage.infrastructure.cache;

import io.lettuce.core.event.EventBus;
import io.lettuce.core.event.connection.DisconnectedEvent;
import io.lettuce.core.resource.ClientResources;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import reactor.core.publisher.Flux;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.CachePortException;
import ru.trkpo.cloudstorage.infrastructure.testing.FixedClockAdapter;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class RedisCacheCircuitTest {

    private static final Duration DELAY = Duration.ofSeconds(3);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ClientResources resources = mock(ClientResources.class);
    private final FixedClockAdapter clock = new FixedClockAdapter(Instant.EPOCH);
    private final RedisCacheCircuit circuit = new RedisCacheCircuit(redis, resources, clock);
    private final RedisCacheAdapter adapter = new RedisCacheAdapter(redis, UUID::randomUUID, circuit);
    private final RedisConnectionFailureException offline = new RedisConnectionFailureException("offline");

    @Test
    void failedEvictionRetiresDataAndOutstandingFillsEvenWhenRedisKeepsTheOldSnapshot() {
        String old = circuit.activePrefix();
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(old + "quota")).thenReturn("stale");
        when(redis.delete(List.of(old + "quota", old + "quota:fill"))).thenThrow(offline);
        var fill = adapter.beginFill("listing", Duration.ofMinutes(5));

        assertThatThrownBy(() -> adapter.evict("quota")).isInstanceOf(CachePortException.class);
        assertThat(adapter.get("quota")).isEmpty();
        assertThat(adapter.beginFill("quota", DELAY)).isSameAs(CachePort.Fill.SKIP);
        adapter.evict("listing");
        clock.advance(DELAY);
        when(redis.execute(any(RedisCallback.class))).thenReturn("PONG");
        assertThat(adapter.get("quota")).isEmpty();
        String current = circuit.activePrefix();
        assertThat(current).isNotNull().isNotEqualTo(old);
        verify(values).get(current + "quota");

        circuit.failed(old);
        assertThat(circuit.activePrefix()).isEqualTo(current);
        clearInvocations(redis);
        fill.publish("stale");
        verifyNoInteractions(redis);
    }

    @Test
    void disconnectedIdleClientAndRestartedApplicationCannotReuseRestoredData() {
        String old = circuit.activePrefix();
        EventBus events = mock(EventBus.class);
        when(resources.eventBus()).thenReturn(events);
        when(events.get()).thenReturn(Flux.just(mock(DisconnectedEvent.class)));
        circuit.watchDisconnects();
        assertThat(circuit.activePrefix()).isNull();
        circuit.close();
        var restarted = new RedisCacheCircuit(redis, resources, clock);
        assertThat(restarted.activePrefix()).isNotEqualTo(old);
    }

    @Test
    void failedProbeRestartsCooldownAndOnlyOneRequestWaitsForTheNextProbe() throws Exception {
        circuit.failed(circuit.activePrefix());
        assertThat(circuit.prefixForRead()).isNull();
        verifyNoInteractions(redis);

        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(redis.execute(any(RedisCallback.class))).thenThrow(offline).thenAnswer(invocation -> {
            started.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return "PONG";
        });
        clock.advance(DELAY);
        assertThat(circuit.prefixForRead()).isNull();
        assertThat(circuit.prefixForRead()).isNull();
        verify(redis).execute(any(RedisCallback.class));
        verifyNoMoreInteractions(redis);

        clock.advance(DELAY);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var probe = pool.submit(circuit::prefixForRead);
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(circuit.prefixForRead()).isNull();
            } finally {
                release.countDown();
            }
            assertThat(probe.get(5, TimeUnit.SECONDS)).isNotNull();
        }
    }
}
