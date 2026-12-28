package ru.trkpo.cloudstorage.web.files;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.preview.PreviewError;
import ru.trkpo.cloudstorage.application.preview.PreviewException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;

@RestControllerAdvice(assignableTypes = FilePreviewController.class)
public class FilePreviewExceptionHandler {

    @ExceptionHandler(PreviewException.class)
    public ResponseEntity<ApiProblem> handlePreviewException(PreviewException exception) {
        PreviewError error = exception.getError();
        var response = ResponseEntity.status(error.status())
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (error == PreviewError.RANGE_NOT_SATISFIABLE) {
            response.header(HttpHeaders.CONTENT_RANGE, "bytes */" + exception.getResourceSize());
        }
        return response.body(ApiProblem.from(error));
    }
}
