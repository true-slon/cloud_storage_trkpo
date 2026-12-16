package ru.trkpo.cloudstorage.web.folders;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.FolderError;
import ru.trkpo.cloudstorage.application.filesystem.FolderException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.objects.ObjectNameController;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestControllerAdvice(assignableTypes = {FolderController.class, ObjectNameController.class})
public class FolderExceptionHandler {

    private final OperationLogService operationLogService;

    public FolderExceptionHandler(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @ExceptionHandler(FolderException.class)
    public ResponseEntity<ApiProblem> handleFolderException(
            FolderException exception,
            HttpServletRequest request
    ) {
        FolderError error = exception.getError();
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

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiProblem> handleUnreadableRequest(HttpServletRequest request) {
        FolderError error = FolderError.INVALID_REQUEST;
        operationLogService.recordFailure(
                new OperationContext(
                        (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                        "FOLDER_CREATE",
                        "FOLDER",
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
