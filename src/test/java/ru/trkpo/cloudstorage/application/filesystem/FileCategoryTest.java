package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FileCategoryTest {

    @Test
    void determinesCategoryFromMimeType() {
        assertEquals(FileCategory.IMAGE, FileCategory.fromMimeType("image/png"));
        assertEquals(FileCategory.VIDEO, FileCategory.fromMimeType("video/mp4"));
        assertEquals(FileCategory.AUDIO, FileCategory.fromMimeType("audio/mpeg"));
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromMimeType("application/pdf"));
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromMimeType("text/plain; charset=UTF-8"));
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromMimeType(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ));
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromMimeType("application/msword"));
        assertEquals(FileCategory.IMAGE, FileCategory.fromMimeType(" IMAGE/JPEG "));
    }

    @Test
    void canListFilesOutsidePreviewCategories() {
        for (String mime : java.util.List.of("application/zip", "application/octet-stream")) {
            var file = new ru.trkpo.cloudstorage.persistence.entity.FileEntity(
                    java.util.UUID.randomUUID(), null, "test.zip", mime, 1, null, "k", false,
                    java.time.Instant.EPOCH, java.time.Instant.EPOCH);
            assertNull(FileItemResponse.from(file, null, "").category());
        }
    }

    @Test
    void returnsNoCategoryForUnsupportedOrMissingMimeType() {
        assertNull(FileCategory.fromMimeType("application/zip"));
        assertNull(FileCategory.fromMimeType("application/octet-stream"));
        assertNull(FileCategory.fromMimeType(null));
    }
}
