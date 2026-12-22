package ru.trkpo.cloudstorage.application.quota;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.storage.QuotaStorage;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QuotaService {

    private final QuotaStorage quotas;

    @Transactional(readOnly = true)
    public StorageQuotaSnapshot getQuota(UUID userId) {
        return quotas.get(userId);
    }

    @Transactional(readOnly = true)
    public void ensureAvailable(UUID userId, long requestedBytes) {
        validateBytes(requestedBytes);
        var current = quotas.current(userId);
        if (requestedBytes > current.limitBytes() - current.usedBytes()) {
            throw new StorageQuotaExceededException();
        }
    }

    @Transactional
    public void addUsedBytes(UUID userId, long bytes) {
        validateBytes(bytes);
        if (bytes != 0 && !quotas.reserve(userId, bytes)) {
            throw new StorageQuotaExceededException();
        }
    }

    @Transactional
    public void releaseUsedBytes(UUID userId, long bytes) {
        validateBytes(bytes);
        if (bytes != 0 && !quotas.release(userId, bytes)) {
            throw new IllegalStateException("Storage usage cannot become negative");
        }
    }

    private static void validateBytes(long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
    }
}
