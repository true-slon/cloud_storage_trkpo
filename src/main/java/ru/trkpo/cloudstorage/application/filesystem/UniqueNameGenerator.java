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
        CopyNameGenerator generator = new CopyNameGenerator();
        return file
                ? generator.uniqueFileName(base, candidate -> taken.contains(NameValidator.comparisonKey(candidate)))
                : generator.uniqueFolderName(base, candidate -> taken.contains(NameValidator.comparisonKey(candidate)));
    }
}
