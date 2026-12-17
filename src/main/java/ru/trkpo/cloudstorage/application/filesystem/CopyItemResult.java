package ru.trkpo.cloudstorage.application.filesystem;

import java.util.UUID;

public record CopyItemResult(MoveObjectType type, UUID sourceId, UUID id) {
}
