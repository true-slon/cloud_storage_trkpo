package ru.trkpo.cloudstorage.application.filesystem;

import java.util.List;
import java.util.UUID;

public record CopyObjectsCommand(
        UUID userId,
        List<ObjectReference> objects,
        UUID destinationFolderId,
        String ipAddress
) {
}
