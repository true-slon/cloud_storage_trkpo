package ru.trkpo.cloudstorage.application.filesystem;

import java.util.List;
public record FolderListingResponse(
        List<FolderItemResponse> folders,
        List<FileItemResponse> files,
        int totalFolders,
        int totalFiles
) {
}
