package ru.trkpo.cloudstorage.web.objects;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveError;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RequiredArgsConstructor
@RestControllerAdvice(assignableTypes = ObjectMoveController.class)
public class ObjectMoveExceptionHandler {

    private final OperationLogService operationLogService;

    @ExceptionHandler(ObjectMoveException.class)
    public ResponseEntity<ApiProblem> handleMoveException(
            ObjectMoveException exception,
            HttpServletRequest request
    ) {
        return problem(exception.getError(), request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiProblem> handleMoveFailure(HttpServletRequest request) {
        return problem(ObjectMoveError.MOVE_FAILED, request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<ApiProblem> handleInvalidRequest(HttpServletRequest request) {
        return problem(ObjectMoveError.INVALID_REQUEST, request);
    }

    private ResponseEntity<ApiProblem> problem(ObjectMoveError error, HttpServletRequest request) {
        operationLogService.recordFailure(
                new OperationContext(
                        (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                        "OBJECT_MOVE",
                        "OBJECT",
                        null,
                        request.getRemoteAddr()
                ),
                error.detail()
        );
        return ApiProblem.from(error).response();
    }
}
