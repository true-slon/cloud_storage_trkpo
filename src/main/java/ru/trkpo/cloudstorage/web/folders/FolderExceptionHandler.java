package ru.trkpo.cloudstorage.web.folders;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.FolderError;
import ru.trkpo.cloudstorage.application.filesystem.FolderException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.objects.RenameController;
import ru.trkpo.cloudstorage.web.objects.ObjectNameController;
import ru.trkpo.cloudstorage.web.objects.PropertiesController;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RequiredArgsConstructor
@RestControllerAdvice(assignableTypes = {
        FolderController.class,
        ObjectNameController.class,
        RenameController.class,
        PropertiesController.class
})
public class FolderExceptionHandler {

    private final OperationLogService operationLogService;

    @ExceptionHandler(FolderException.class)
    public ResponseEntity<ApiProblem> handleFolderException(
            FolderException exception,
            HttpServletRequest request
    ) {
        return ApiProblem.from(exception.getError()).response();
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiProblem> handleUnreadableRequest(HttpServletRequest request) {
        String path = request.getServletPath();
        boolean rename = "PATCH".equals(request.getMethod())
                && (path.startsWith("/api/files/") || path.startsWith("/api/folders/"));
        String operationType = rename
                ? (path.startsWith("/api/files/") ? "FILE_RENAME" : "FOLDER_RENAME")
                : "FOLDER_CREATE";
        String entityType = path.startsWith("/api/files/") ? "FILE" : "FOLDER";
        UUID entityId = null;
        if (rename) {
            String id = path.substring(path.lastIndexOf('/') + 1);
            try {
                entityId = UUID.fromString(id);
            } catch (IllegalArgumentException ignored) {
                entityId = null;
            }
        }
        FolderError error = FolderError.INVALID_REQUEST;
        operationLogService.recordFailure(
                new OperationContext(
                        (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                        operationType,
                        entityType,
                        entityId,
                        request.getRemoteAddr()
                ),
                error.detail()
        );
        return ApiProblem.from(error).response();
    }
}
