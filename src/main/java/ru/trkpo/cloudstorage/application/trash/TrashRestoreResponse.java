package ru.trkpo.cloudstorage.application.trash;

import java.util.UUID;

public record TrashRestoreResponse(
        UUID objectId,
        String objectType,
        String name,
        String restoredPath,
        boolean restoredToRoot,
        String notification
) {
}
