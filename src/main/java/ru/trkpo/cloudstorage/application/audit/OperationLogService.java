package ru.trkpo.cloudstorage.application.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.OperationLogStorage;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class OperationLogService {

    private final OperationLogStorage operations;
    private final ClockPort clock;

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
        operations.append(context, outcome, errorMessage, clock.now());
    }
}
