package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.http.HttpStatus;

public enum FolderError {
    UNAUTHORIZED("UNAUTHORIZED", HttpStatus.UNAUTHORIZED, "Необходимо войти в систему"),
    ACCESS_DENIED("ACCESS_DENIED", HttpStatus.FORBIDDEN, "Нет доступа к объекту"),
    NAME_EMPTY("NAME_EMPTY", HttpStatus.BAD_REQUEST, "Название не может быть пустым"),
    NAME_TOO_LONG("NAME_TOO_LONG", HttpStatus.BAD_REQUEST, "Название не должно превышать 255 символов"),
    NAME_INVALID_CHARACTER("NAME_INVALID_CHARACTER", HttpStatus.BAD_REQUEST, "Недопустимый символ в названии"),
    NAME_CONFLICT("NAME_CONFLICT", HttpStatus.CONFLICT, "Объект с таким названием уже существует"),
    OBJECT_NOT_FOUND(
            "OBJECT_NOT_FOUND",
            HttpStatus.NOT_FOUND,
            "Объект не найден. Возможно, он был удалён"
    ),
    TARGET_FOLDER_NOT_FOUND(
            "TARGET_FOLDER_NOT_FOUND",
            HttpStatus.NOT_FOUND,
            "Папка назначения не найдена"
    ),
    INVALID_REQUEST("INVALID_REQUEST", HttpStatus.BAD_REQUEST, "Некорректный запрос");

    private final String code;
    private final HttpStatus status;
    private final String detail;

    FolderError(String code, HttpStatus status, String detail) {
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
