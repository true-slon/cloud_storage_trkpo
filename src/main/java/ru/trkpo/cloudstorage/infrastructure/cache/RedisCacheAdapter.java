package ru.trkpo.cloudstorage.infrastructure.cache;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.CachePortException;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

@Component
public class RedisCacheAdapter implements CachePort {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisCacheAdapter.class);

    private final StringRedisTemplate redisTemplate;

    public RedisCacheAdapter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Optional<String> get(String key) {
        requireKey(key);
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(key));
        } catch (DataAccessException e) {
            logCacheFailure("read", key, e);
            return Optional.empty();
        }
    }

    @Override
    public void put(String key, String value, Duration timeToLive) {
        requireKey(key);
        Objects.requireNonNull(value, "value must not be null");
        Objects.requireNonNull(timeToLive, "timeToLive must not be null");
        if (timeToLive.isZero() || timeToLive.isNegative()) {
            throw new IllegalArgumentException("timeToLive must be positive");
        }

        try {
            redisTemplate.opsForValue().set(key, value, timeToLive);
        } catch (DataAccessException e) {
            logCacheFailure("write", key, e);
        }
    }

    @Override
    public void evict(String key) {
        requireKey(key);
        try {
            redisTemplate.delete(key);
        } catch (DataAccessException e) {
            logCacheFailure("evict", key, e);
        }
    }

    private static void logCacheFailure(String operation, String key, DataAccessException cause) {
        var problem = new CachePortException(
                "Could not " + operation + " cache key '" + key + "'"
        );
        LOGGER.warn("{}", problem, cause);
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
    }
}
