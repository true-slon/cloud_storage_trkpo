package ru.trkpo.cloudstorage.application.filesystem;

import lombok.Getter;

@Getter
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
}
