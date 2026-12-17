package ru.trkpo.cloudstorage.application.filesystem;

public class FolderException extends RuntimeException {

    private final FolderError error;

    public FolderException(FolderError error) {
        super(error.detail());
        this.error = error;
    }

    public FolderError getError() {
        return error;
    }
}
