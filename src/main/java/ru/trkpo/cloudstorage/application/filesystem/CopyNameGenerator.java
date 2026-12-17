package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.function.Predicate;

@Component
public class CopyNameGenerator {

    private static final int MAX_NAME_CODE_POINTS = 255;

    public String uniqueFileName(String originalName, Predicate<String> exists) {
        Objects.requireNonNull(originalName, "originalName must not be null");
        int extensionStart = originalName.lastIndexOf('.');
        boolean hasExtension = extensionStart > 0;
        String name = hasExtension ? originalName.substring(0, extensionStart) : originalName;
        String extension = hasExtension ? originalName.substring(extensionStart) : "";
        return uniqueName(name, extension, exists);
    }

    public String uniqueFolderName(String originalName, Predicate<String> exists) {
        return uniqueName(originalName, "", exists);
    }

    private String uniqueName(String name, String extension, Predicate<String> exists) {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(exists, "exists must not be null");
        if (!exists.test(name + extension)) {
            return name + extension;
        }

        for (long number = 1; ; number++) {
            String suffix = " (" + number + ")";
            int availableNameCodePoints = MAX_NAME_CODE_POINTS
                    - suffix.codePointCount(0, suffix.length())
                    - extension.codePointCount(0, extension.length());
            if (availableNameCodePoints < 0) {
                throw new IllegalArgumentException("Name extension leaves no room for a copy suffix");
            }
            String candidate = prefixByCodePoints(name, availableNameCodePoints) + suffix + extension;
            if (!exists.test(candidate)) {
                return candidate;
            }
        }
    }

    private static String prefixByCodePoints(String value, int maxCodePoints) {
        int codePoints = value.codePointCount(0, value.length());
        if (codePoints <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }
}
