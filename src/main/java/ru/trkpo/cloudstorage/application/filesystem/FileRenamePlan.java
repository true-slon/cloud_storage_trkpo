package ru.trkpo.cloudstorage.application.filesystem;

public record FileRenamePlan(
        String targetName,
        boolean changed,
        String base,
        String extension,
        boolean extensionChanged
) {

    public static FileRenamePlan of(
            String currentFullName,
            String currentExtension,
            String rawNewName
    ) {
        String target = NameValidator.withInheritedExtension(rawNewName, currentExtension);
        NameValidator.NameParts parts = NameValidator.splitFileName(target);
        return new FileRenamePlan(
                target,
                !target.equals(currentFullName),
                parts.base(),
                parts.extension(),
                !NameValidator.sameExtension(currentExtension, parts.extension())
        );
    }
}
