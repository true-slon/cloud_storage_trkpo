package ru.trkpo.cloudstorage.application.trash;

import java.util.List;
import java.util.UUID;

public record MoveToTrashCommand(
        UUID userId,
        List<UUID> fileIds,
        List<UUID> folderIds,
        String ipAddress
) {
}
