package ru.trkpo.cloudstorage.application.filesystem;

public enum FileCategory {
    IMAGE,
    VIDEO,
    DOCUMENT,
    AUDIO;

    public static FileCategory fromMimeType(String mimeType) {
        if (mimeType.startsWith("image/")) {
            return IMAGE;
        }
        if (mimeType.startsWith("video/")) {
            return VIDEO;
        }
        if (mimeType.startsWith("audio/")) {
            return AUDIO;
        }
        return DOCUMENT;
    }
}
