package ru.trkpo.cloudstorage.application.filesystem;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ObjectReference(
        @NotNull MoveObjectType type,
        @NotNull UUID id
) {
}
