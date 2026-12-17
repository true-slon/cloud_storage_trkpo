package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UniqueNameGeneratorTest {

    @Test
    void returnsFreeNameAsIs() {
        assertEquals(
                "отчёт.pdf",
                UniqueNameGenerator.generate("отчёт.pdf", true, List.of("другое.pdf"))
        );
        assertEquals(
                "Работа",
                UniqueNameGenerator.generate("Работа", false, List.of())
        );
    }

    @Test
    void usesSmallestFreeNumberAndPlacesFileSuffixBeforeExtension() {
        assertEquals(
                "отчёт (1).pdf",
                UniqueNameGenerator.generate("отчёт.pdf", true, List.of("отчёт.pdf"))
        );
        assertEquals(
                "a (2).txt",
                UniqueNameGenerator.generate(
                        "a.txt",
                        true,
                        List.of("a.txt", "a (1).txt", "a (3).txt")
                )
        );
        assertEquals(
                "Работа (1)",
                UniqueNameGenerator.generate("Работа", false, List.of("Работа"))
        );
    }

    @Test
    void comparesNamesCaseAndOuterSpacesInsensitively() {
        assertEquals(
                "Отчёт (1).PDF",
                UniqueNameGenerator.generate("Отчёт.PDF", true, List.of("  отчёт.pdf "))
        );
        assertEquals(
                "work (1)",
                UniqueNameGenerator.generate("  work ", false, List.of("WORK"))
        );
    }

    @Test
    void keepsGeneratedNameWithinLengthLimit() {
        String stem = "а".repeat(251);
        String name = stem + ".pdf";
        String result = UniqueNameGenerator.generate(name, true, List.of(name));

        assertEquals(255, result.length());
        assertTrue(result.endsWith(" (1).pdf"));
    }
}
