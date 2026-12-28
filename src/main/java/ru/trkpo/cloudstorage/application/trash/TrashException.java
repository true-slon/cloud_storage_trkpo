package ru.trkpo.cloudstorage.application.trash;

import lombok.Getter;

@Getter
public class TrashException extends RuntimeException {

    private final TrashError error;

    public TrashException(TrashError error) {
        super(error.detail());
        this.error = error;
    }

    public TrashException(TrashError error, Throwable cause) {
        super(error.detail(), cause);
        this.error = error;
    }
}
