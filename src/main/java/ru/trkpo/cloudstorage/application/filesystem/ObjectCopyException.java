package ru.trkpo.cloudstorage.application.filesystem;

public class ObjectCopyException extends RuntimeException {

    private final ObjectCopyError error;

    public ObjectCopyException(ObjectCopyError error) {
        super(error.detail());
        this.error = error;
    }

    public ObjectCopyException(ObjectCopyError error, Throwable cause) {
        super(error.detail(), cause);
        this.error = error;
    }

    public ObjectCopyError getError() {
        return error;
    }
}
