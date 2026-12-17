package ru.trkpo.cloudstorage.application.audit;

import java.util.UUID;

public record OperationContext(
        UUID userId,
        String operationType,
        String entityType,
        UUID entityId,
        String ipAddress
) {

    public OperationContext {
        if (operationType == null || operationType.isBlank()) {
            throw new IllegalArgumentException("operationType must not be blank");
        }
        if (operationType.length() > 64) {
            throw new IllegalArgumentException("operationType must be at most 64 characters");
        }
        if (entityType != null && entityType.length() > 32) {
            throw new IllegalArgumentException("entityType must be at most 32 characters");
        }
        if (ipAddress != null && ipAddress.length() > 45) {
            throw new IllegalArgumentException("ipAddress must be at most 45 characters");
        }
    }
}
