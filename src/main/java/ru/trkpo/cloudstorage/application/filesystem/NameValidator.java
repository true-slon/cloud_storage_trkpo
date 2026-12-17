package ru.trkpo.cloudstorage.application.filesystem;

import java.util.Locale;
import java.util.Optional;

public final class NameValidator {

    public static final int MAX_LENGTH = 255;

    public record NameParts(String base, String extension) {
    }

    private NameValidator() {
    }

    public static String normalize(String name) {
        return name == null ? "" : name.strip();
    }

    public static String comparisonKey(String name) {
        return normalize(name).toLowerCase(Locale.ROOT);
    }

    public static Optional<NameError> validate(String name, boolean file) {
        String normalized = normalize(name);
        if (normalized.isEmpty()) {
            return Optional.of(NameError.NAME_EMPTY);
        }
        if (normalized.codePointCount(0, normalized.length()) > MAX_LENGTH) {
            return Optional.of(NameError.NAME_TOO_LONG);
        }

        int dots = 0;
        for (int i = 0; i < normalized.length(); ) {
            int codePoint = normalized.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint)
                    || codePoint == ' '
                    || codePoint == '-'
                    || codePoint == '_') {
                continue;
            }
            if (codePoint == '.' && file) {
                dots++;
                continue;
            }
            return Optional.of(NameError.NAME_INVALID_CHARACTER);
        }

        if (dots > 1) {
            return Optional.of(NameError.NAME_INVALID_CHARACTER);
        }
        if (dots == 1) {
            int dot = normalized.indexOf('.');
            if (dot == 0 || dot == normalized.length() - 1) {
                return Optional.of(NameError.NAME_INVALID_CHARACTER);
            }
        }
        return Optional.empty();
    }

    public static String withInheritedExtension(String newName, String oldExtension) {
        String normalized = normalize(newName);
        if (normalized.isEmpty()
                || normalized.indexOf('.') >= 0
                || oldExtension == null
                || oldExtension.isBlank()) {
            return normalized;
        }
        return normalized + "." + oldExtension.strip();
    }

    public static NameParts splitFileName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            return new NameParts(name.substring(0, dot), name.substring(dot + 1));
        }
        return new NameParts(name, null);
    }

    public static boolean sameExtension(String first, String second) {
        String normalizedFirst = first == null ? "" : first.strip();
        String normalizedSecond = second == null ? "" : second.strip();
        return normalizedFirst.equalsIgnoreCase(normalizedSecond);
    }
}
