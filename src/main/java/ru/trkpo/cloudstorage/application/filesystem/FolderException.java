package ru.trkpo.cloudstorage.application.filesystem;

import lombok.Getter;

@Getter
public class FolderException extends RuntimeException {

    private final FolderError error;

    public FolderException(FolderError error) {
        super(error.detail());
        this.error = error;
    }
}
