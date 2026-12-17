package ru.trkpo.cloudstorage.application.audit;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.persistence.entity.OperationLogEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.OperationLogRepository;

import java.util.Objects;

@Service
public class OperationLogService {

    private final OperationLogRepository operationLogRepository;
    private final EntityManager entityManager;
    private final ClockPort clock;

    public OperationLogService(
            OperationLogRepository operationLogRepository,
            EntityManager entityManager,
            ClockPort clock
    ) {
        this.operationLogRepository = operationLogRepository;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Transactional
    public void recordSuccess(OperationContext context) {
        record(context, OperationOutcome.SUCCESS, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(OperationContext context, String reason) {
        recordFailureInCurrentTransaction(context, reason);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordFailureInCurrentTransaction(OperationContext context, String reason) {
        Objects.requireNonNull(reason, "reason must not be null");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
        record(context, OperationOutcome.FAILURE, reason);
    }

    private void record(OperationContext context, OperationOutcome outcome, String errorMessage) {
        Objects.requireNonNull(context, "context must not be null");
        UserEntity user = context.userId() == null
                ? null
                : entityManager.getReference(UserEntity.class, context.userId());
        var entry = new OperationLogEntity(
                user,
                context.operationType(),
                context.entityType(),
                context.entityId(),
                outcome.name(),
                context.ipAddress(),
                errorMessage,
                clock.now()
        );
        operationLogRepository.saveAndFlush(entry);
    }
}
