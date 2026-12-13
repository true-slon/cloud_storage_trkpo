package ru.trkpo.cloudstorage.infrastructure.testing;

import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class InMemoryCacheAdapter implements CachePort {

    private final ClockPort clock;
    private final ConcurrentMap<String, CacheEntry> entries = new ConcurrentHashMap<>();

    public InMemoryCacheAdapter(ClockPort clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public Optional<String> get(String key) {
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
    public void put(String key, String value, Duration timeToLive) {
        requireKey(key);
        Objects.requireNonNull(value, "value must not be null");
        Objects.requireNonNull(timeToLive, "timeToLive must not be null");
        if (timeToLive.isZero() || timeToLive.isNegative()) {
            throw new IllegalArgumentException("timeToLive must be positive");
        }
        entries.put(key, new CacheEntry(value, clock.now().plus(timeToLive)));
    }

    @Override
    public void evict(String key) {
        requireKey(key);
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
