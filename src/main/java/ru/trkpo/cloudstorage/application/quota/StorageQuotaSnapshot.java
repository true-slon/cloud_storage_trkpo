package ru.trkpo.cloudstorage.application.quota;

public record StorageQuotaSnapshot(long usedBytes, long limitBytes) {

    public double usagePercentage() {
        return (double) usedBytes * 100 / limitBytes;
    }
}
