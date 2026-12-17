package ru.trkpo.cloudstorage.web.files;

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
        ApiProblem problem = new ApiProblem(
                "about:blank",
                error.status().getReasonPhrase(),
                error.status().value(),
                error.detail(),
                error.code()
        );
        if (error == PreviewError.RANGE_NOT_SATISFIABLE) {
            return ResponseEntity.status(error.status())
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + exception.getResourceSize())
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
        return ResponseEntity.status(error.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
