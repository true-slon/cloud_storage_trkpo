package ru.trkpo.cloudstorage.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "files")
public class FileEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_user_id", nullable = false)
    private UserEntity owner;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(name = "mime_type", nullable = false, length = 255)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "checksum_sha256", length = 64)
    private String checksumSha256;

    @Column(name = "storage_object_key", nullable = false, unique = true, length = 1024)
    private String storageObjectKey;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    @Enumerated(EnumType.STRING)
    @Column(name = "preview_status", nullable = false, length = 16)
    private FilePreviewStatus previewStatus = FilePreviewStatus.PENDING;

    @Column(name = "preview_storage_key", length = 1024)
    private String previewStorageKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FileEntity() {
    }

    public FileEntity(
            UUID id,
            UserEntity owner,
            String name,
            String mimeType,
            long sizeBytes,
            String checksumSha256,
            String storageObjectKey,
            boolean deleted,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.owner = owner;
        this.name = name;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.checksumSha256 = checksumSha256;
        this.storageObjectKey = storageObjectKey;
        this.deleted = deleted;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UserEntity getOwner() {
        return owner;
    }

    public String getName() {
        return name;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getChecksumSha256() {
        return checksumSha256;
    }

    public String getStorageObjectKey() {
        return storageObjectKey;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public FilePreviewStatus getPreviewStatus() {
        return previewStatus;
    }

    public String getPreviewStorageKey() {
        return previewStorageKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

  public void markModified(Instant modifiedAt) { 
      this.updatedAt = modifiedAt; 
  } 
 
  public void rename(String name, Instant updatedAt) { 
      this.name = name; 
      this.updatedAt = updatedAt; 
  }

    public void restore(String newName, Instant now) {
        name = newName;
        deleted = false;
        updatedAt = now;
    }

    public void replaceContent(String mimeType, long sizeBytes, String storageObjectKey, Instant now) {
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.storageObjectKey = storageObjectKey;
        checksumSha256 = null;
        previewStatus = FilePreviewStatus.PENDING;
        previewStorageKey = null;
        updatedAt = now;
    }
}
