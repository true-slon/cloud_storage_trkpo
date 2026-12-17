package ru.trkpo.cloudstorage.application.trash;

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

    public TrashError getError() {
        return error;
    }
}
