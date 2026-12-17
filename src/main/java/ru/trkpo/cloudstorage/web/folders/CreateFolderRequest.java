package ru.trkpo.cloudstorage.web.folders;

import java.util.UUID;

public record CreateFolderRequest(String folderName, UUID parentFolderId) {
}
