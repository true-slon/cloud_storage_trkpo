package ru.trkpo.cloudstorage.web.search;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.filesystem.FolderException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;

@RestControllerAdvice(assignableTypes = SearchController.class)
public class SearchExceptionHandler {

    @ExceptionHandler(FolderException.class)
    public ResponseEntity<ApiProblem> handleFolderException(FolderException exception) {
        return ApiProblem.from(exception.getError()).response();
    }
}
