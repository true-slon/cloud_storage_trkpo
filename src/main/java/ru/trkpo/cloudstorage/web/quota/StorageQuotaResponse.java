package ru.trkpo.cloudstorage.web.quota;

import ru.trkpo.cloudstorage.application.quota.StorageQuotaSnapshot;

public record StorageQuotaResponse(
        long storageUsedBytes,
        long storageLimitBytes,
        double usagePercentage
) {

    public static StorageQuotaResponse from(StorageQuotaSnapshot quota) {
        return new StorageQuotaResponse(
                quota.usedBytes(),
                quota.limitBytes(),
                quota.usagePercentage()
        );
    }
}
