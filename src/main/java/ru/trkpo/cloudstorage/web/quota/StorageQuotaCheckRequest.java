package ru.trkpo.cloudstorage.web.quota;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record StorageQuotaCheckRequest(
        @NotNull
        @PositiveOrZero
        Long totalSizeBytes
) {
}
