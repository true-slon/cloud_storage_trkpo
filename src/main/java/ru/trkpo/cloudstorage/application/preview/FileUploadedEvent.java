package ru.trkpo.cloudstorage.application.preview;

import java.util.UUID;

public record FileUploadedEvent(UUID fileId, String storageKey) {

    public FileUploadedEvent(UUID fileId) {
        this(fileId, "files/" + fileId);
    }
}
