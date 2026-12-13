package ru.trkpo.cloudstorage.web.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.auth.RegistrationError;
import ru.trkpo.cloudstorage.application.auth.RegistrationException;
import ru.trkpo.cloudstorage.web.auth.RegistrationController;

@RestControllerAdvice(assignableTypes = RegistrationController.class)
public class RegistrationExceptionHandler {

    private final OperationLogService operationLogService;

    public RegistrationExceptionHandler(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @ExceptionHandler(RegistrationException.class)
    public ResponseEntity<ApiProblem> handleRegistrationException(
            RegistrationException exception,
            HttpServletRequest request
    ) {
        return error(exception.getError(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiProblem> handleValidationException(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        var errors = exception.getBindingResult();
        RegistrationError error;
        if (errors.hasFieldErrors("email")) {
            error = RegistrationError.INVALID_EMAIL;
        } else if (errors.hasFieldErrors("password")) {
            error = RegistrationError.PASSWORD_TOO_SHORT;
        } else if (errors.hasFieldErrors("displayName")) {
            error = RegistrationError.INVALID_DISPLAY_NAME;
        } else {
            error = RegistrationError.INVALID_REQUEST;
        }
        return error(error, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiProblem> handleUnreadableRequest(HttpServletRequest request) {
        return error(RegistrationError.INVALID_REQUEST, request);
    }

    private ResponseEntity<ApiProblem> error(RegistrationError error, HttpServletRequest request) {
        operationLogService.recordFailure(
                new OperationContext(null, "USER_REGISTER", "USER", null, request.getRemoteAddr()),
                error.detail()
        );
        var problem = new ApiProblem(
                "about:blank",
                "Bad Request",
                HttpStatus.BAD_REQUEST.value(),
                error.detail(),
                error.code()
        );
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
