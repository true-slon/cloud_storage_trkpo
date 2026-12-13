package ru.trkpo.cloudstorage.application.quota;

public class StorageQuotaExceededException extends RuntimeException {

    public StorageQuotaExceededException() {
        super("Storage quota exceeded");
    }
}
