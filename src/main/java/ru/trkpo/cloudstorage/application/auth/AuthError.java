package ru.trkpo.cloudstorage.application.auth;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.springframework.http.HttpStatus;
import ru.trkpo.cloudstorage.application.ApplicationError;

@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum AuthError implements ApplicationError {
    INVALID_CREDENTIALS("INVALID_CREDENTIALS", "Неверный email или пароль"),
    UNAUTHORIZED("UNAUTHORIZED", "Сессия недействительна или истекла");

    private final String code;
    private final String detail;
    private final HttpStatus status = HttpStatus.UNAUTHORIZED;
}
