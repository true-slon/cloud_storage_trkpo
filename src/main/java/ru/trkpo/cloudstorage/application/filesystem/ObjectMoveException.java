package ru.trkpo.cloudstorage.application.filesystem;

import lombok.Getter;

@Getter
public class ObjectMoveException extends RuntimeException {

    private final ObjectMoveError error;

    public ObjectMoveException(ObjectMoveError error) {
        super(error.detail());
        this.error = error;
    }
}
