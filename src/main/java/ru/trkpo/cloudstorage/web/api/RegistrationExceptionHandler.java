package ru.trkpo.cloudstorage.web.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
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

import java.net.URI;

@RestControllerAdvice(assignableTypes = RegistrationController.class)
public class RegistrationExceptionHandler {

    private final OperationLogService operationLogService;

    public RegistrationExceptionHandler(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @ExceptionHandler({
            RegistrationException.class,
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<ProblemDetail> handleRegistrationError(
            Exception exception,
            HttpServletRequest request
    ) {
        return error(errorFor(exception), request);
    }

    private ResponseEntity<ProblemDetail> error(
            RegistrationError error,
            HttpServletRequest request
    ) {
        operationLogService.recordFailure(
                new OperationContext(null, "USER_REGISTER", "USER", null, request.getRemoteAddr()),
                error.detail()
        );
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.detail());
        problem.setType(URI.create("about:blank"));
        problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
        problem.setProperty("code", error.code());
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static RegistrationError errorFor(Exception exception) {
        if (exception instanceof RegistrationException registrationException) {
            return registrationException.getError();
        }
        if (exception instanceof MethodArgumentNotValidException validationException) {
            var errors = validationException.getBindingResult();
            if (errors.hasFieldErrors("email")) {
                return RegistrationError.INVALID_EMAIL;
            }
            if (errors.hasFieldErrors("password")) {
                return RegistrationError.PASSWORD_TOO_SHORT;
            }
            if (errors.hasFieldErrors("displayName")) {
                return RegistrationError.INVALID_DISPLAY_NAME;
            }
        }
        return RegistrationError.INVALID_REQUEST;
    }
}
