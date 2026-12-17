package ru.trkpo.cloudstorage.web.search;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.filesystem.FolderError;
import ru.trkpo.cloudstorage.application.filesystem.FolderException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;

@RestControllerAdvice(assignableTypes = SearchController.class)
public class SearchExceptionHandler {

    @ExceptionHandler(FolderException.class)
    public ResponseEntity<ApiProblem> handleFolderException(FolderException exception) {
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
}
