package ru.trkpo.cloudstorage.application.preview;

import java.util.UUID;

public record FileUploadedEvent(UUID fileId) {
}
