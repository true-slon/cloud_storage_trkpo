package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationOutcome;
import ru.trkpo.cloudstorage.persistence.entity.OperationLogEntity;
import ru.trkpo.cloudstorage.persistence.repository.OperationLogRepository;

import java.time.Instant;

@Component
@RequiredArgsConstructor
public class OperationLogStorage {

    private final OperationLogRepository operations;
    private final UserStorage users;

    public void append(OperationContext context, OperationOutcome outcome, String errorMessage, Instant now) {
        var user = context.userId() == null ? null : users.reference(context.userId());
        operations.saveAndFlush(new OperationLogEntity(
                user, context.operationType(), context.entityType(), context.entityId(),
                outcome.name(), context.ipAddress(), errorMessage, now
        ));
    }
}
