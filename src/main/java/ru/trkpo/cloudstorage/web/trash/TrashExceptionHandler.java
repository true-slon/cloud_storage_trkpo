package ru.trkpo.cloudstorage.web.trash;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.trash.TrashError;
import ru.trkpo.cloudstorage.application.trash.TrashException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestControllerAdvice(assignableTypes = TrashController.class)
public class TrashExceptionHandler {

    private final OperationLogService operationLogService;

    public TrashExceptionHandler(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @ExceptionHandler(TrashException.class)
    public ResponseEntity<ApiProblem> handleTrashException(
            TrashException exception,
            HttpServletRequest request
    ) {
        TrashError error = exception.getError();
        operationLogService.recordFailure(
                new OperationContext(
                        (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                        operationType(request),
                        "TRASH",
                        null,
                        request.getRemoteAddr()
                ),
                error.detail()
        );
        return ResponseEntity.status(error.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ApiProblem(
                        "about:blank",
                        error.status().getReasonPhrase(),
                        error.status().value(),
                        error.detail(),
                        error.code()
                ));
    }

    private static String operationType(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.endsWith("/restore")) {
            return "TRASH_RESTORE";
        }
        if ("DELETE".equals(request.getMethod())
                && (path.equals("/api/trash") || path.startsWith("/api/trash/"))) {
            return "TRASH_PURGE";
        }
        return "TRASH_MOVE";
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiProblem> handleUnreadableRequest(HttpServletRequest request) {
        TrashError error = TrashError.INVALID_REQUEST;
        operationLogService.recordFailure(
                new OperationContext(
                        (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                        "TRASH_MOVE",
                        "TRASH",
                        null,
                        request.getRemoteAddr()
                ),
                error.detail()
        );
        return ResponseEntity.status(error.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ApiProblem(
                        "about:blank",
                        error.status().getReasonPhrase(),
                        error.status().value(),
                        error.detail(),
                        error.code()
                ));
    }
}
