package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameValidatorTest {

    @Test
    void emptyAndTooLongNames() {
        assertEquals(Optional.of(NameError.NAME_EMPTY), NameValidator.validate(null, false));
        assertEquals(Optional.of(NameError.NAME_EMPTY), NameValidator.validate("   ", false));
        assertEquals(Optional.of(NameError.NAME_TOO_LONG), NameValidator.validate("a".repeat(256), false));
        assertTrue(NameValidator.validate("a".repeat(255), false).isEmpty());
    }

    @Test
    void validatesAllowedCharacters() {
        assertTrue(NameValidator.validate("Проект 1 - итог", false).isEmpty());
        assertTrue(NameValidator.validate("отчёт.pdf", true).isEmpty());
        assertEquals(
                Optional.of(NameError.NAME_INVALID_CHARACTER),
                NameValidator.validate("архив.2026", false)
        );
        assertEquals(
                Optional.of(NameError.NAME_INVALID_CHARACTER),
                NameValidator.validate("архив.tar.gz", true)
        );
        assertEquals(
                Optional.of(NameError.NAME_INVALID_CHARACTER),
                NameValidator.validate("a/b", true)
        );
    }

    @Test
    void normalizesAndComparesCaseInsensitively() {
        assertEquals("отчёт", NameValidator.normalize("  отчёт "));
        assertEquals(
                NameValidator.comparisonKey("Отчёт"),
                NameValidator.comparisonKey("  оТЧЁТ ")
        );
        assertFalse(NameValidator.comparisonKey("a b").equals(NameValidator.comparisonKey("ab")));
    }

    @Test
    void inheritsFileExtension() {
        assertEquals("отчёт_2026.pdf",
                NameValidator.withInheritedExtension("отчёт_2026", "pdf"));
        assertEquals("отчёт_2026.docx",
                NameValidator.withInheritedExtension("отчёт_2026.docx", "pdf"));
    }
}
