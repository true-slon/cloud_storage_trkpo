package ru.trkpo.cloudstorage.web.files;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.UploadError;
import ru.trkpo.cloudstorage.application.filesystem.UploadException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestControllerAdvice(assignableTypes = FileController.class)
public class FileUploadExceptionHandler {

    private final OperationLogService operationLogService;

    public FileUploadExceptionHandler(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @ExceptionHandler(UploadException.class)
    public ResponseEntity<ApiProblem> handleUploadException(
            UploadException exception,
            HttpServletRequest request
    ) {
        return problem(exception.getError(), request);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiProblem> handleMaxUploadSizeExceeded(HttpServletRequest request) {
        UploadError error = request.getRequestURI().endsWith("/batch")
                ? UploadError.BATCH_TOO_LARGE
                : UploadError.FILE_TOO_LARGE;
        return problem(error, request);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiProblem> handleMissingPart(HttpServletRequest request) {
        return problem(UploadError.NO_FILES, request);
    }

    private ResponseEntity<ApiProblem> problem(UploadError error, HttpServletRequest request) {
        operationLogService.recordFailure(
                new OperationContext(
                        (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                        "FILE_UPLOAD",
                        "FILE",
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
