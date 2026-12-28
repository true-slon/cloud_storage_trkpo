package ru.trkpo.cloudstorage.infrastructure.cache;

import io.lettuce.core.RedisException;
import io.lettuce.core.event.connection.DisconnectedEvent;
import io.lettuce.core.resource.ClientResources;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
class RedisCacheCircuit {

    private static final Duration RETRY_DELAY = Duration.ofSeconds(3);

    private final StringRedisTemplate redis;
    private final ClientResources clientResources;
    private final ClockPort clock;

    // A restart, disconnect or failed eviction can leave both data and fill markers in Redis.
    // The single API instance never reuses a prefix, even if Redis restores an old snapshot.
    private volatile String prefix = freshPrefix();
    private Instant retryAt = Instant.MIN;
    private boolean probing;
    private Disposable disconnects;

    @PostConstruct
    void watchDisconnects() {
        disconnects = clientResources.eventBus().get()
                .ofType(DisconnectedEvent.class)
                .subscribe(event -> disconnect());
    }

    @PreDestroy
    void close() {
        disconnects.dispose();
    }

    String activePrefix() {
        return prefix;
    }

    String prefixForRead() {
        String current = prefix;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (prefix != null || probing || clock.now().isBefore(retryAt)) {
                return prefix;
            }
            probing = true;
        }

        // Do not block concurrent requests on a network call. They can read from PostgreSQL.
        boolean available = false;
        try {
            available = "PONG".equals(redis.execute((RedisCallback<String>) connection -> connection.ping()));
        } catch (DataAccessException | RedisException failure) {
            log.debug("Redis cache probe failed", failure);
        } finally {
            finishProbe(available);
        }
        return prefix;
    }

    synchronized void failed(String attemptedPrefix) {
        if (attemptedPrefix.equals(prefix)) {
            disconnect();
        }
    }

    private synchronized void disconnect() {
        if (prefix != null) {
            prefix = null;
            retryAt = clock.now().plus(RETRY_DELAY);
            log.warn("Redis cache unavailable, using PostgreSQL");
        }
    }

    private synchronized void finishProbe(boolean available) {
        probing = false;
        if (available) {
            prefix = freshPrefix();
            log.info("Redis cache available, starting with an empty cache");
        } else {
            retryAt = clock.now().plus(RETRY_DELAY);
        }
    }

    private static String freshPrefix() {
        return "cloud-storage:" + UUID.randomUUID() + ":";
    }
}
