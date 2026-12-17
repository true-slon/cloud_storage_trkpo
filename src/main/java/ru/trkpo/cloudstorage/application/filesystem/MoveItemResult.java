package ru.trkpo.cloudstorage.application.filesystem;

import java.util.UUID;

public record MoveItemResult(
        MoveObjectType type,
        UUID id,
        ObjectMoveStatus status
) {
}
