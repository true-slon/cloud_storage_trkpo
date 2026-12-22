package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaSnapshot;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class QuotaStorage {

    private final UserRepository users;
    private final StorageCache cache;

    public StorageQuotaSnapshot get(UUID userId) {
        return cache.getOrLoad(cacheKey(userId), () -> current(userId), QuotaStorage::parse, QuotaStorage::encode);
    }

    // Capacity checks must see the database value, even when the display snapshot is cached.
    public StorageQuotaSnapshot current(UUID userId) {
        var user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("User not found"));
        return new StorageQuotaSnapshot(user.getStorageUsedBytes(), user.getStorageLimitBytes());
    }

    public boolean reserve(UUID userId, long bytes) {
        return changed(userId, users.addUsedBytesWithinLimit(userId, bytes));
    }

    public boolean release(UUID userId, long bytes) {
        return changed(userId, users.releaseUsedBytes(userId, bytes));
    }

    private boolean changed(UUID userId, int updated) {
        if (updated == 0) {
            if (!users.existsById(userId)) {
                throw new IllegalArgumentException("User not found");
            }
            return false;
        }
        cache.evictAfterCommit(cacheKey(userId));
        return true;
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
}
