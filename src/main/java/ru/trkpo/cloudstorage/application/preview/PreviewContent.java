package ru.trkpo.cloudstorage.application.preview;

import java.io.InputStream;

public record PreviewContent(
        InputStream content,
        String contentType,
        String fileName,
        long contentLength,
        long totalLength,
        long rangeStart,
        boolean partial
) {
}
