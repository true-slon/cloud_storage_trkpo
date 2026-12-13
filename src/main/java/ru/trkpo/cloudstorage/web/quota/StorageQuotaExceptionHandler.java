package ru.trkpo.cloudstorage.web.quota;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;

@RestControllerAdvice(assignableTypes = StorageQuotaController.class)
public class StorageQuotaExceptionHandler {

    @ExceptionHandler(StorageQuotaExceededException.class)
    public ResponseEntity<ApiProblem> handleQuotaExceeded() {
        return problem(
                HttpStatus.INSUFFICIENT_STORAGE,
                "Недостаточно места в хранилище",
                "STORAGE_QUOTA_EXCEEDED"
        );
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentNotValidException.class
    })
    public ResponseEntity<ApiProblem> handleInvalidRequest() {
        return problem(HttpStatus.BAD_REQUEST, "Некорректный запрос", "INVALID_REQUEST");
    }

    private static ResponseEntity<ApiProblem> problem(
            HttpStatus status,
            String detail,
            String code
    ) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ApiProblem(
                        "about:blank",
                        status.getReasonPhrase(),
                        status.value(),
                        detail,
                        code
                ));
    }
}
