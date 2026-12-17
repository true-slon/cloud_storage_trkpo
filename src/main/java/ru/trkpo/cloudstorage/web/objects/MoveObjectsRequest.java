package ru.trkpo.cloudstorage.web.objects;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import ru.trkpo.cloudstorage.application.filesystem.ObjectReference;

import java.util.List;
import java.util.UUID;

public record MoveObjectsRequest(
        @JsonAlias("items") @NotEmpty List<@NotNull @Valid ObjectReference> objects,
        @JsonAlias("targetFolderId") UUID destinationFolderId
) {
}
