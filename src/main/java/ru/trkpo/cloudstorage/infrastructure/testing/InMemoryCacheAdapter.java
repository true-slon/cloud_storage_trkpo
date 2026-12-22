package ru.trkpo.cloudstorage.infrastructure.testing;

import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class InMemoryCacheAdapter implements CachePort {

    private final ClockPort clock;
    private final Map<String, CacheEntry> entries = new HashMap<>();
    private final Map<String, Object> fills = new HashMap<>();

    public InMemoryCacheAdapter(ClockPort clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public synchronized Optional<String> get(String key) {
        requireKey(key);
        CacheEntry entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (!clock.now().isBefore(entry.expiresAt())) {
            entries.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public synchronized Fill beginFill(String key, Duration timeToLive) {
        requireKey(key);
        Object token = new Object();
        fills.put(key, token);
        return value -> publish(key, token, value, timeToLive);
    }

    private synchronized void publish(String key, Object token, String value, Duration timeToLive) {
        if (fills.remove(key, token)) {
            entries.put(key, new CacheEntry(value, clock.now().plus(timeToLive)));
        }
    }

    @Override
    public synchronized void evict(String key) {
        requireKey(key);
        fills.remove(key);
        entries.remove(key);
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
    }

    private record CacheEntry(String value, Instant expiresAt) {
    }
}
