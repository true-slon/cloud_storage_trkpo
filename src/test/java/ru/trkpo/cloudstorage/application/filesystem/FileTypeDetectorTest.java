package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileTypeDetectorTest {

    private final FileTypeDetector detector = new FileTypeDetector();

    @Test
    void detectsCommonTypesByFilename() {
        assertEquals("application/pdf", detector.detectByName("report.pdf"));
        assertEquals("image/png", detector.detectByName("image.png"));
        assertEquals("application/octet-stream", detector.detectByName("unknown.extension"));
    }
}
