package ru.trkpo.cloudstorage.web.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import ru.trkpo.cloudstorage.application.ApplicationError;

public record ApiProblem(
        String type,
        String title,
        int status,
        String detail,
        String code
) {
    public static ApiProblem from(ApplicationError error) {
        return of(error.status(), error.detail(), error.code());
    }

    public static ApiProblem of(HttpStatus status, String detail, String code) {
        return new ApiProblem("about:blank", status.getReasonPhrase(), status.value(), detail, code);
    }

    public ResponseEntity<ApiProblem> response() {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(this);
    }
}
