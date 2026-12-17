package ru.trkpo.cloudstorage.application.port;

public class MediaConversionException extends RuntimeException {

    public MediaConversionException(String message) {
        super(message);
    }

    public MediaConversionException(String message, Throwable cause) {
        super(message, cause);
    }
}
