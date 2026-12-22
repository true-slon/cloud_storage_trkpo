package ru.trkpo.cloudstorage.application.port;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum MediaFormat {
    WEBP("webp"),
    WEBM("webm"),
    MP3("mp3"),
    MP4("mp4");

    private final String extension;
}
