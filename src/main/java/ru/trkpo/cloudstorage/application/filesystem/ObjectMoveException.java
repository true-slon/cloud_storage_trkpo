package ru.trkpo.cloudstorage.application.filesystem;

public class ObjectMoveException extends RuntimeException {

    private final ObjectMoveError error;

    public ObjectMoveException(ObjectMoveError error) {
        super(error.detail());
        this.error = error;
    }

    public ObjectMoveError getError() {
        return error;
    }
}
