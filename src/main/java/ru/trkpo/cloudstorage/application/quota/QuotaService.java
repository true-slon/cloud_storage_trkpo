package ru.trkpo.cloudstorage.application.quota;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.time.Duration;
import java.util.UUID;

@Service
public class QuotaService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private final UserRepository userRepository;
    private final CachePort cachePort;
    private final CacheInvalidator cacheInvalidator;

    public QuotaService(
            UserRepository userRepository,
            CachePort cachePort,
            CacheInvalidator cacheInvalidator
    ) {
        this.userRepository = userRepository;
        this.cachePort = cachePort;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Transactional(readOnly = true)
    public StorageQuotaSnapshot getQuota(UUID userId) {
        String key = cacheKey(userId);
        return cachePort.get(key)
                .map(QuotaService::parse)
                .orElseGet(() -> userRepository.findById(userId)
                        .map(user -> {
                            var quota = new StorageQuotaSnapshot(
                                    user.getStorageUsedBytes(),
                                    user.getStorageLimitBytes()
                            );
                            cachePort.put(key, encode(quota), CACHE_TTL);
                            return quota;
                        })
                        .orElseThrow(() -> new IllegalArgumentException("User not found")));
    }

    @Transactional(readOnly = true)
    public void ensureAvailable(UUID userId, long requestedBytes) {
        validateBytes(requestedBytes);
        var user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        long availableBytes = user.getStorageLimitBytes() - user.getStorageUsedBytes();
        if (requestedBytes > availableBytes) {
            throw new StorageQuotaExceededException();
        }
    }

    @Transactional
    public void addUsedBytes(UUID userId, long bytes) {
        validateBytes(bytes);
        if (bytes == 0) {
            return;
        }
        int updated = userRepository.addUsedBytesWithinLimit(userId, bytes);
        if (updated == 0) {
            if (!userRepository.existsById(userId)) {
                throw new IllegalArgumentException("User not found");
            }
            throw new StorageQuotaExceededException();
        }
        cacheInvalidator.evictAfterCommit(cacheKey(userId));
    }

    @Transactional
    public void releaseUsedBytes(UUID userId, long bytes) {
        validateBytes(bytes);
        if (bytes == 0) {
            return;
        }
        int updated = userRepository.releaseUsedBytes(userId, bytes);
        if (updated == 0) {
            if (!userRepository.existsById(userId)) {
                throw new IllegalArgumentException("User not found");
            }
            throw new IllegalStateException("Storage usage cannot become negative");
        }
        cacheInvalidator.evictAfterCommit(cacheKey(userId));
    }

    private static String cacheKey(UUID userId) {
        return "user:quota:" + userId;
    }

    private static String encode(StorageQuotaSnapshot quota) {
        return quota.usedBytes() + ":" + quota.limitBytes();
    }

    private static StorageQuotaSnapshot parse(String value) {
        String[] parts = value.split(":", -1);
        if (parts.length != 2) {
            throw new IllegalStateException("Invalid quota cache entry");
        }
        try {
            return new StorageQuotaSnapshot(Long.parseLong(parts[0]), Long.parseLong(parts[1]));
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Invalid quota cache entry", exception);
        }
    }

    private static void validateBytes(long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
    }
}
