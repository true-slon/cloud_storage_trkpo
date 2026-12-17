package ru.trkpo.cloudstorage.application.filesystem;

import java.util.UUID;

public final class NameDTOs {

    private NameDTOs() {
    }

    public record ExistingObject(
            ObjectType type,
            UUID id,
            String name
    ) {
    }

    public record CheckNameResponse(
            String normalizedName,
            boolean valid,
            String error,
            boolean exists,
            ExistingObject existingObject
    ) {
    }

    public record GenerateCopyNameResponse(String name) {
    }
}
