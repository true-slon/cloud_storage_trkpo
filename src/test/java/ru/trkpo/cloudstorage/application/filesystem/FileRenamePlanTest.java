package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileRenamePlanTest {

    @Test
    void preservesExistingExtensionWhenMissingFromNewName() {
        FileRenamePlan plan = FileRenamePlan.of("report.pdf", "pdf", "report 2026");

        assertEquals("report 2026.pdf", plan.targetName());
        assertEquals("report 2026", plan.base());
        assertEquals("pdf", plan.extension());
        assertTrue(plan.changed());
        assertFalse(plan.extensionChanged());
    }

    @Test
    void appliesNewExtensionWhenProvided() {
        FileRenamePlan plan = FileRenamePlan.of("report.pdf", "pdf", "report.docx");

        assertEquals("report.docx", plan.targetName());
        assertEquals("report", plan.base());
        assertEquals("docx", plan.extension());
        assertTrue(plan.changed());
        assertTrue(plan.extensionChanged());
    }

    @Test
    void reportsUnchangedNameAfterNormalizationAndExtensionInheritance() {
        assertFalse(FileRenamePlan.of("report.pdf", "pdf", "report.pdf").changed());
        assertFalse(FileRenamePlan.of("report.pdf", "pdf", " report.pdf ").changed());
        assertFalse(FileRenamePlan.of("report.pdf", "pdf", "report").changed());
        assertFalse(FileRenamePlan.of("readme", null, "readme").changed());
    }

    @Test
    void caseOnlyChangesDoNotTriggerMimeRedetection() {
        FileRenamePlan plan = FileRenamePlan.of("report.pdf", "pdf", "Report.PDF");

        assertTrue(plan.changed());
        assertFalse(plan.extensionChanged());
        assertEquals("PDF", plan.extension());
    }

    @Test
    void supportsFilesWithoutExtension() {
        FileRenamePlan withoutExtension = FileRenamePlan.of("readme", null, "notes");
        assertEquals("notes", withoutExtension.targetName());
        assertEquals(null, withoutExtension.extension());
        assertFalse(withoutExtension.extensionChanged());

        FileRenamePlan withExtension = FileRenamePlan.of("readme", "", "notes.txt");
        assertEquals("txt", withExtension.extension());
        assertTrue(withExtension.extensionChanged());
    }

    @Test
    void leavesEmptyInputForNameValidation() {
        FileRenamePlan plan = FileRenamePlan.of("report.pdf", "pdf", "  ");

        assertEquals("", plan.targetName());
        assertTrue(plan.changed());
        assertEquals(Optional.of(NameError.NAME_EMPTY), NameValidator.validate(plan.targetName(), true));
    }

    @Test
    void validatesTheCompleteTargetNameAsAFile() {
        assertTrue(NameValidator.validate(
                FileRenamePlan.of("a.pdf", "pdf", "new report").targetName(),
                true
        ).isEmpty());
        assertEquals(Optional.of(NameError.NAME_INVALID_CHARACTER),
                NameValidator.validate(FileRenamePlan.of("a.pdf", "pdf", "a.b.c").targetName(), true));
        assertEquals(Optional.of(NameError.NAME_INVALID_CHARACTER),
                NameValidator.validate(FileRenamePlan.of("a.pdf", "pdf", "a/b").targetName(), true));
    }

    @Test
    void splitsFileNameAtLastDotAndTreatsLeadingOrTrailingDotsAsPartOfBase() {
        assertEquals(new NameValidator.NameParts("report", "pdf"),
                NameValidator.splitFileName("report.pdf"));
        assertEquals(new NameValidator.NameParts("a.b", "gz"),
                NameValidator.splitFileName("a.b.gz"));
        assertEquals(new NameValidator.NameParts("readme", null),
                NameValidator.splitFileName("readme"));
        assertEquals(new NameValidator.NameParts(".env", null),
                NameValidator.splitFileName(".env"));
        assertEquals(new NameValidator.NameParts("name.", null),
                NameValidator.splitFileName("name."));
    }

    @Test
    void comparesExtensionsCaseInsensitively() {
        assertTrue(NameValidator.sameExtension("pdf", "PDF"));
        assertTrue(NameValidator.sameExtension(null, ""));
        assertTrue(NameValidator.sameExtension(null, null));
        assertFalse(NameValidator.sameExtension("pdf", "docx"));
        assertFalse(NameValidator.sameExtension("pdf", null));
    }
}
