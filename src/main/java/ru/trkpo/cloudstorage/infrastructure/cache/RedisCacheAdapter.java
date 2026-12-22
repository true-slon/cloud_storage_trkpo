package ru.trkpo.cloudstorage.infrastructure.cache;

import io.lettuce.core.RedisException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.CachePortException;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class RedisCacheAdapter implements CachePort {

    private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final IdGeneratorPort ids;
    private final RedisCacheCircuit circuit;

    @Override
    public Optional<String> get(String key) {
        requireKey(key);
        String prefix = circuit.prefixForRead();
        if (prefix == null) {
            return Optional.empty();
        }
        try {
            String value = redisTemplate.opsForValue().get(prefix + key);
            return prefix.equals(circuit.activePrefix()) ? Optional.ofNullable(value) : Optional.empty();
        } catch (DataAccessException | RedisException e) {
            circuit.failed(prefix);
            throw new CachePortException("Could not read cache key '" + key + "'", e);
        }
    }

    @Override
    public Fill beginFill(String key, Duration timeToLive) {
        requireKey(key);
        String prefix = circuit.activePrefix();
        if (prefix == null) {
            return Fill.SKIP;
        }
        String token = ids.nextId().toString();
        String marker = prefix + key + ":fill";
        try {
            // A newer reader can supersede this one without waiting for its database query.
            redisTemplate.opsForValue().set(marker, token, timeToLive);
        } catch (DataAccessException | RedisException e) {
            circuit.failed(prefix);
            throw new CachePortException("Could not reserve cache key '" + key + "'", e);
        }
        return value -> {
            if (!prefix.equals(circuit.activePrefix())) {
                return;
            }
            try {
                redisTemplate.execute(PUBLISH, List.of(prefix + key, marker),
                        token, value, Long.toString(timeToLive.toMillis()));
            } catch (DataAccessException | RedisException e) {
                circuit.failed(prefix);
                throw new CachePortException("Could not write cache key '" + key + "'", e);
            }
        };
    }

    @Override
    public void evict(String key) {
        requireKey(key);
        String prefix = circuit.activePrefix();
        if (prefix == null) {
            return;
        }
        try {
            redisTemplate.delete(List.of(prefix + key, prefix + key + ":fill"));
        } catch (DataAccessException | RedisException e) {
            circuit.failed(prefix);
            throw new CachePortException("Could not evict cache key '" + key + "'", e);
        }
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
    }
}
