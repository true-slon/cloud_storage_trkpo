package ru.trkpo.cloudstorage.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Embeddable
public class FileFolderLinkId implements Serializable {

    @Column(name = "file_id", nullable = false)
    private UUID fileId;

    @Column(name = "folder_id", nullable = false)
    private UUID folderId;
}
