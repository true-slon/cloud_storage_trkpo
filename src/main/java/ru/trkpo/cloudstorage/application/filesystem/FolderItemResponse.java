package ru.trkpo.cloudstorage.application.filesystem;

import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;

import java.time.Instant;
import java.util.UUID;

public record FolderItemResponse(
        UUID id,
        String folderName,
        String fullPath,
        UUID parentFolderId,
        Instant createdAt,
        Instant updatedAt
) {

    public static FolderItemResponse from(FolderEntity folder) {
        return new FolderItemResponse(
                folder.getId(),
                folder.getName(),
                folder.getFullPath(),
                folder.getParent() == null ? null : folder.getParent().getId(),
                folder.getCreatedAt(),
                folder.getUpdatedAt()
        );
    }
}
