package ru.trkpo.cloudstorage.application.preview;

public class PreviewException extends RuntimeException {

    private final PreviewError error;

    public PreviewException(PreviewError error) {
        super(error.detail());
        this.error = error;
    }

    public PreviewException(PreviewError error, Throwable cause) {
        super(error.detail(), cause);
        this.error = error;
    }

    public PreviewError getError() {
        return error;
    }
}
