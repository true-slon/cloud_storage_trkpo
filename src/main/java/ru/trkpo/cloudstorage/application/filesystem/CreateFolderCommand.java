package ru.trkpo.cloudstorage.application.filesystem;

import java.util.UUID;

public record CreateFolderCommand(
        UUID userId,
        String folderName,
        UUID parentFolderId,
        String ipAddress
) {
}
