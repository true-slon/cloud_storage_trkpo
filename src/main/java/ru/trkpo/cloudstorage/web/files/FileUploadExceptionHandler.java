package ru.trkpo.cloudstorage.web.files;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.UploadError;
import ru.trkpo.cloudstorage.application.filesystem.UploadException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RequiredArgsConstructor
// Multipart parsing can fail before Spring has selected a controller.
@RestControllerAdvice
public class FileUploadExceptionHandler {

    private final OperationLogService operationLogService;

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

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiProblem> handleMalformedMultipart(HttpServletRequest request) {
        return problem(UploadError.INVALID_BATCH, request);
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
        return ApiProblem.from(error).response();
    }
}
