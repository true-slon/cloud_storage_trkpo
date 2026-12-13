package ru.trkpo.cloudstorage.application.port;

public class StoragePortException extends RuntimeException {

    public StoragePortException(String message) {
        super(message);
    }

    public StoragePortException(String message, Throwable cause) {
        super(message, cause);
    }
}
