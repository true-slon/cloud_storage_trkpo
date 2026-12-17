package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.http.HttpStatus;

public enum ObjectMoveError {
    ACCESS_DENIED("ACCESS_DENIED", HttpStatus.FORBIDDEN, "Нет доступа к объекту"),
    OBJECT_NOT_FOUND("OBJECT_NOT_FOUND", HttpStatus.NOT_FOUND, "Объект не найден"),
    TARGET_FOLDER_NOT_FOUND("TARGET_FOLDER_NOT_FOUND", HttpStatus.NOT_FOUND, "Папка назначения не найдена"),
    CANNOT_MOVE_TO_SELF_OR_DESCENDANT(
            "CANNOT_MOVE_TO_SELF_OR_DESCENDANT",
            HttpStatus.BAD_REQUEST,
            "Нельзя поместить папку в саму себя или в её подпапку"
    ),
    MOVE_FAILED("MOVE_FAILED", HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось переместить объект"),
    INVALID_REQUEST("INVALID_REQUEST", HttpStatus.BAD_REQUEST, "Некорректный запрос");

    private final String code;
    private final HttpStatus status;
    private final String detail;

    ObjectMoveError(String code, HttpStatus status, String detail) {
        this.code = code;
        this.status = status;
        this.detail = detail;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public String detail() {
        return detail;
    }
}
