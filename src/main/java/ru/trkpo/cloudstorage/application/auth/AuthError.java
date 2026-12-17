package ru.trkpo.cloudstorage.application.auth;

public enum AuthError {
    INVALID_CREDENTIALS("INVALID_CREDENTIALS", "Неверный email или пароль"),
    UNAUTHORIZED("UNAUTHORIZED", "Сессия недействительна или истекла");

    private final String code;
    private final String detail;

    AuthError(String code, String detail) {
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
