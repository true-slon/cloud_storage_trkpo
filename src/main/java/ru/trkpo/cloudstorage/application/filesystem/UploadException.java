package ru.trkpo.cloudstorage.application.filesystem;

public class UploadException extends RuntimeException {

    private final UploadError error;

    public UploadException(UploadError error) {
        super(error.detail());
        this.error = error;
    }

    public UploadException(UploadError error, Throwable cause) {
        super(error.detail(), cause);
        this.error = error;
    }

    public UploadError getError() {
        return error;
    }
}
