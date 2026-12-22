package ru.trkpo.cloudstorage.application.auth;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.springframework.http.HttpStatus;
import ru.trkpo.cloudstorage.application.ApplicationError;

@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum RegistrationError implements ApplicationError {
    USER_ALREADY_EXISTS("USER_ALREADY_EXISTS", "Пользователь с таким email уже существует"),
    INVALID_EMAIL("INVALID_EMAIL", "Некорректный email"),
    PASSWORD_TOO_SHORT("PASSWORD_TOO_SHORT", "Пароль должен содержать не менее 8 символов"),
    INVALID_DISPLAY_NAME("INVALID_DISPLAY_NAME", "Некорректное имя пользователя"),
    INVALID_REQUEST("INVALID_REQUEST", "Некорректный запрос");

    private final String code;
    private final String detail;
    private final HttpStatus status = HttpStatus.BAD_REQUEST;
}
