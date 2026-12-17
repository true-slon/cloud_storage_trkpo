package ru.trkpo.cloudstorage.web.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.auth.AuthError;
import ru.trkpo.cloudstorage.application.auth.AuthException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;

@RestControllerAdvice(assignableTypes = AuthController.class)
public class AuthExceptionHandler {

    private final OperationLogService operationLogService;

    public AuthExceptionHandler(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ApiProblem> handleAuthException(
            AuthException exception,
            HttpServletRequest request
    ) {
        return error(exception.getError(), request);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiProblem> handleMissingHeader(HttpServletRequest request) {
        return error(AuthError.UNAUTHORIZED, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiProblem> handleUnreadableRequest(HttpServletRequest request) {
        return error(errorForPath(request), request);
    }

    private ResponseEntity<ApiProblem> error(AuthError error, HttpServletRequest request) {
        operationLogService.recordFailure(
                new OperationContext(null, operationType(request), "SESSION", null, request.getRemoteAddr()),
                error.detail()
        );
        var problem = new ApiProblem(
                "about:blank",
                "Unauthorized",
                401,
                error.detail(),
                error.code()
        );
        return ResponseEntity.status(401)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static AuthError errorForPath(HttpServletRequest request) {
        return request.getRequestURI().endsWith("/login")
                ? AuthError.INVALID_CREDENTIALS
                : AuthError.UNAUTHORIZED;
    }

    private static String operationType(HttpServletRequest request) {
        return switch (request.getRequestURI()) {
            case "/app/v1/auth/login" -> "USER_LOGIN";
            case "/app/v1/auth/refresh" -> "USER_REFRESH";
            case "/app/v1/auth/logout" -> "USER_LOGOUT";
            case "/app/v1/auth/me" -> "USER_ME";
            default -> "USER_AUTH";
        };
    }
}
