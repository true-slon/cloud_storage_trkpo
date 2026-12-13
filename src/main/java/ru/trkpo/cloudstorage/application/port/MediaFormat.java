package ru.trkpo.cloudstorage.application.port;

public enum MediaFormat {
    WEBP("webp"),
    WEBM("webm"),
    MP3("mp3"),
    MP4("mp4");

    private final String extension;

    MediaFormat(String extension) {
        this.extension = extension;
    }

    public String extension() {
        return extension;
    }
}
