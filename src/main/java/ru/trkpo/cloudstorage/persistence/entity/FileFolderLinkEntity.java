package ru.trkpo.cloudstorage.persistence.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.persistence.Column;

import java.time.Instant;

@Entity
@Table(name = "link_files_folders")
public class FileFolderLinkEntity {

    @EmbeddedId
    private FileFolderLinkId id;

    @MapsId("fileId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "file_id", nullable = false)
    private FileEntity file;

    @MapsId("folderId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "folder_id", nullable = false)
    private FolderEntity folder;

    @Column(name = "linked_at", nullable = false)
    private Instant linkedAt;

    protected FileFolderLinkEntity() {
    }

    public FileFolderLinkEntity(
            FileFolderLinkId id,
            FileEntity file,
            FolderEntity folder,
            Instant linkedAt
    ) {
        this.id = id;
        this.file = file;
        this.folder = folder;
        this.linkedAt = linkedAt;
    }

    public FileFolderLinkId getId() {
        return id;
    }

    public FileEntity getFile() {
        return file;
    }

    public FolderEntity getFolder() {
        return folder;
    }

    public Instant getLinkedAt() {
        return linkedAt;
    }
}
