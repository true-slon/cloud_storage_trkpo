package ru.trkpo.cloudstorage.application.filesystem;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ObjectReference(
        @NotNull MoveObjectType type,
        @NotNull UUID id,
        MoveConflictResolution resolution,
        String newName
) {

    public ObjectReference(MoveObjectType type, UUID id) {
        this(type, id, null, null);
    }
}
