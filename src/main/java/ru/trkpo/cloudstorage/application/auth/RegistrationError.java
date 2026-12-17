package ru.trkpo.cloudstorage.application.auth;

public enum RegistrationError {
    USER_ALREADY_EXISTS("USER_ALREADY_EXISTS", "Пользователь с таким email уже существует"),
    INVALID_EMAIL("INVALID_EMAIL", "Некорректный email"),
    PASSWORD_TOO_SHORT("PASSWORD_TOO_SHORT", "Пароль должен содержать не менее 8 символов"),
    INVALID_DISPLAY_NAME("INVALID_DISPLAY_NAME", "Некорректное имя пользователя"),
    INVALID_REQUEST("INVALID_REQUEST", "Некорректный запрос");

    private final String code;
    private final String detail;

    RegistrationError(String code, String detail) {
        this.code = code;
        this.detail = detail;
    }

    public String code() {
        return code;
    }

    public String detail() {
        return detail;
    }
}
