package ru.trkpo.cloudstorage.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class FileFolderLinkId implements Serializable {

    @Column(name = "file_id", nullable = false)
    private UUID fileId;

    @Column(name = "folder_id", nullable = false)
    private UUID folderId;

    protected FileFolderLinkId() {
    }

    public FileFolderLinkId(UUID fileId, UUID folderId) {
        this.fileId = fileId;
        this.folderId = folderId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FileFolderLinkId that)) {
            return false;
        }
        return Objects.equals(fileId, that.fileId)
                && Objects.equals(folderId, that.folderId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(fileId, folderId);
    }
}
