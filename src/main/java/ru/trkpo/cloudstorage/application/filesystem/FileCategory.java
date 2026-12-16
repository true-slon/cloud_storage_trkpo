package ru.trkpo.cloudstorage.application.filesystem;

import java.util.Locale;

public enum FileCategory {
    IMAGE,
    VIDEO,
    DOCUMENT,
    AUDIO;

    public static FileCategory fromMimeType(String mimeType) {
        if (mimeType == null) {
            return null;
        }
        String mime = mimeType.strip().toLowerCase(Locale.ROOT);
        int parameters = mime.indexOf(';');
        if (parameters >= 0) {
            mime = mime.substring(0, parameters).strip();
        }
        if (mime.startsWith("image/")) {
            return IMAGE;
        }
        if (mime.startsWith("video/")) {
            return VIDEO;
        }
        if (mime.startsWith("audio/")) {
            return AUDIO;
        }
        if (mime.startsWith("text/")
                || mime.equals("application/pdf")
                || mime.equals("application/rtf")
                || mime.equals("application/msword")
                || mime.startsWith("application/vnd.ms-")
                || mime.startsWith("application/vnd.openxmlformats-officedocument.")
                || mime.startsWith("application/vnd.oasis.opendocument.")) {
            return DOCUMENT;
        }
        return null;
    }
}
