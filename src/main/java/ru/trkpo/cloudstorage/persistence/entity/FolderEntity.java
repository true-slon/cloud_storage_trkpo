package ru.trkpo.cloudstorage.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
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
@Table(name = "folders")
public class FolderEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_user_id", nullable = false)
    private UserEntity owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_folder_id")
    private FolderEntity parent;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(name = "full_path", nullable = false, columnDefinition = "text")
    private String fullPath;

    @Column(name = "total_size_bytes", nullable = false)
    private long totalSizeBytes;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public FolderEntity(
            UUID id,
            UserEntity owner,
            FolderEntity parent,
            String name,
            String fullPath,
            long totalSizeBytes,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.owner = owner;
        this.parent = parent;
        this.name = name;
        this.fullPath = fullPath;
        this.totalSizeBytes = totalSizeBytes;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public void updateLocation(FolderEntity parent, String fullPath, Instant updatedAt) {
        updateLocation(parent, this.name, fullPath, updatedAt);
    }

    public void updateLocation(FolderEntity parent, String name, String fullPath, Instant updatedAt) {
        this.parent = parent;
        rename(name, fullPath, updatedAt);
    }

    public void rename(String name, String fullPath, Instant updatedAt) {
        this.name = name;
        this.fullPath = fullPath;
        this.updatedAt = updatedAt;
    }

    public void restore(FolderEntity newParent, String newName, String newFullPath, Instant now) {
        parent = newParent;
        name = newName;
        fullPath = newFullPath;
        deleted = false;
        updatedAt = now;
    }

    public void updateFullPath(String newFullPath, Instant now) {
        fullPath = newFullPath;
        updatedAt = now;
    }
}
