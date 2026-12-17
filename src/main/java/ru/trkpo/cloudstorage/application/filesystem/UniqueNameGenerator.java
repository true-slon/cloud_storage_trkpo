package ru.trkpo.cloudstorage.application.filesystem;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

public final class UniqueNameGenerator {

    private UniqueNameGenerator() {
    }

    public static String generate(String name, boolean file, Collection<String> existingNames) {
        String base = NameValidator.normalize(name);
        Set<String> taken = new HashSet<>();
        for (String existing : existingNames) {
            if (existing != null) {
                taken.add(NameValidator.comparisonKey(existing));
            }
        }
        if (!taken.contains(NameValidator.comparisonKey(base))) {
            return base;
        }

        int dot = file ? extensionDot(base) : -1;
        String stem = dot < 0 ? base : base.substring(0, dot);
        String extension = dot < 0 ? "" : base.substring(dot);

        for (int number = 1; ; number++) {
            String candidate = build(stem, " (" + number + ")", extension);
            if (!taken.contains(NameValidator.comparisonKey(candidate))) {
                return candidate;
            }
        }
    }

    private static int extensionDot(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && dot < name.length() - 1 ? dot : -1;
    }

    private static String build(String stem, String suffix, String extension) {
        String result = stem + suffix + extension;
        int excess = result.codePointCount(0, result.length()) - NameValidator.MAX_LENGTH;
        if (excess <= 0) {
            return result;
        }
        int keep = Math.max(stem.codePointCount(0, stem.length()) - excess, 0);
        String cut = stem.substring(0, stem.offsetByCodePoints(0, keep)).stripTrailing();
        return cut + suffix + extension;
    }
}
