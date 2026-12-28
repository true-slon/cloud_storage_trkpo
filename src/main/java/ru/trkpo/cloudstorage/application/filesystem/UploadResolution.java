package ru.trkpo.cloudstorage.application.filesystem;

import java.util.UUID;

public record UploadResolution(Action action, UUID replaceFileId) {

    public static final UploadResolution CREATE = new UploadResolution(Action.CREATE, null);

    public enum Action {
        CREATE,
        REPLACE,
        COPY
    }
}
