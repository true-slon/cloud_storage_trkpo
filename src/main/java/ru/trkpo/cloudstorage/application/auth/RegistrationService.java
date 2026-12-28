package ru.trkpo.cloudstorage.application.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaPolicy;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class RegistrationService {

    private static final String EMAIL_UNIQUE_CONSTRAINT = "ux_dat_users_email_lower";

    private final UserStorage userStorage;
    private final PasswordEncoder passwordEncoder;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;

    @Transactional
    public RegisteredUser register(RegistrationCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String email = command.email().strip();
        if (userStorage.emailExists(email)) {
            throw new RegistrationException(RegistrationError.USER_ALREADY_EXISTS);
        }

        String displayName = displayNameOrEmailLocalPart(command.displayName(), email);
        var createdAt = clock.now();
        var user = new UserEntity(
                idGenerator.nextId(),
                email,
                passwordEncoder.encode(command.password()),
                displayName,
                StorageQuotaPolicy.DEFAULT_LIMIT_BYTES,
                createdAt
        );

        try {
            userStorage.create(user);
        } catch (DataIntegrityViolationException exception) {
            if (isEmailUniqueConstraintViolation(exception)) {
                throw new RegistrationException(RegistrationError.USER_ALREADY_EXISTS);
            }
            throw exception;
        }

        operationLogService.recordSuccess(new OperationContext(
                user.getId(),
                "USER_REGISTER",
                "USER",
                user.getId(),
                command.ipAddress()
        ));

        return new RegisteredUser(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getStorageLimitBytes(),
                user.getCreatedAt()
        );
    }

    private static String displayNameOrEmailLocalPart(String displayName, String email) {
        if (displayName == null || displayName.isBlank()) {
            return email.substring(0, email.indexOf('@'));
        }
        return displayName.strip();
    }

    private static boolean isEmailUniqueConstraintViolation(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                    && EMAIL_UNIQUE_CONSTRAINT.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
