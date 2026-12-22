package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CopyNameGeneratorTest {

    private final CopyNameGenerator generator = new CopyNameGenerator();

    @Test
    void pathologicalExtensionStillLeavesRoomForBaseAndSuffix() {
        String name = "x." + "a".repeat(253);
        String generated = generator.uniqueFileName(name, name::equals);
        assertEquals(255, generated.length());
        assertEquals("x (1).", generated.substring(0, 6));
    }

    @Test
    void preservesExtensionAndUsesFirstAvailableCopyNumber() {
        String result = generator.uniqueFileName(
                "report.pdf",
                candidate -> candidate.equals("report.pdf") || candidate.equals("report (1).pdf")
        );

        assertEquals("report (2).pdf", result);
    }

    @Test
    void leavesNameUnchangedWhenItDoesNotCollide() {
        assertEquals("archive.tar.gz", generator.uniqueFileName("archive.tar.gz", candidate -> false));
    }

    @Test
    void truncatesLongBaseByCodePointWithoutRemovingExtension() {
        String original = "😀".repeat(250) + ".txt";
        String result = generator.uniqueFileName(original, candidate -> candidate.equals(original));

        assertEquals(255, result.codePointCount(0, result.length()));
        assertEquals(".txt", result.substring(result.length() - 4));
        assertEquals(" (1)", result.substring(result.length() - 8, result.length() - 4));
    }
}
