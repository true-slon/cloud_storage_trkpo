package ru.trkpo.cloudstorage.application.preview;

public class PreviewException extends RuntimeException {

    private final PreviewError error;
    private final long resourceSize;

    public PreviewException(PreviewError error) {
        super(error.detail());
        this.error = error;
        this.resourceSize = -1;
    }

    public PreviewException(PreviewError error, Throwable cause) {
        super(error.detail(), cause);
        this.error = error;
        this.resourceSize = -1;
    }

    public PreviewException(PreviewError error, long resourceSize) {
        super(error.detail());
        this.error = error;
        this.resourceSize = resourceSize;
    }

    public PreviewError getError() {
        return error;
    }

    public long getResourceSize() {
        return resourceSize;
    }
}
