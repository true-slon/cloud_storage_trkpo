package ru.trkpo.cloudstorage.application.preview;

import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

public final class PreviewStorageKeys {

    private PreviewStorageKeys() {
    }

    public static String forFile(FileEntity file, String extension) {
        String versionedPrefix = "files/" + file.getId() + "-";
        String sourceKey = file.getStorageObjectKey();
        String version = sourceKey.startsWith(versionedPrefix)
                ? sourceKey.substring(versionedPrefix.length())
                : null;
        String previewBase = "previews/" + file.getId();
        return (version == null ? previewBase : previewBase + "-" + version) + "." + extension;
    }
}
