package ru.trkpo.cloudstorage.application.port;

import java.time.Duration;
import java.util.Optional;

public interface CachePort {

    Optional<String> get(String key);

    // Reserve before reading the database. Eviction also cancels outstanding fills.
    Fill beginFill(String key, Duration timeToLive);

    @FunctionalInterface
    interface Fill {
        // Skip encoding a response while the cache is offline.
        Fill SKIP = ignored -> {};

        void publish(String value);
    }

    void evict(String key);
}
