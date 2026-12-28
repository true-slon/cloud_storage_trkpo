package ru.trkpo.cloudstorage.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "trash_bin")
public class TrashEntryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_user_id", nullable = false)
    private UserEntity owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "file_id")
    private FileEntity file;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "folder_id")
    private FolderEntity folder;

    @Column(name = "original_path", nullable = false, columnDefinition = "text")
    private String originalPath;

    @Column(name = "deleted_at", nullable = false)
    private Instant deletedAt;

    @Column(name = "auto_delete_at", nullable = false)
    private Instant autoDeleteAt;

    public TrashEntryEntity(
            UserEntity owner,
            FileEntity file,
            FolderEntity folder,
            String originalPath,
            Instant deletedAt,
            Instant autoDeleteAt
    ) {
        if ((file == null) == (folder == null)) {
            throw new IllegalArgumentException("Exactly one trash target must be set");
        }
        this.owner = owner;
        this.file = file;
        this.folder = folder;
        this.originalPath = originalPath;
        this.deletedAt = deletedAt;
        this.autoDeleteAt = autoDeleteAt;
    }
}
