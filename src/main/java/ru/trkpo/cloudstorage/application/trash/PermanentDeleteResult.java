package ru.trkpo.cloudstorage.application.trash;

public record PermanentDeleteResult(
        int deletedFiles,
        int deletedFolders,
        long releasedBytes
) {
}
