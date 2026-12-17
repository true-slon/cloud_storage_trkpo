package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.http.HttpStatus;

public enum ObjectCopyError {
    ACCESS_DENIED("ACCESS_DENIED", HttpStatus.FORBIDDEN, "Нет доступа к объекту"),
    OBJECT_NOT_FOUND("OBJECT_NOT_FOUND", HttpStatus.NOT_FOUND, "Объект не найден"),
    TARGET_FOLDER_NOT_FOUND("TARGET_FOLDER_NOT_FOUND", HttpStatus.NOT_FOUND, "Папка назначения не найдена"),
    CANNOT_MOVE_TO_SELF_OR_DESCENDANT(
            "CANNOT_MOVE_TO_SELF_OR_DESCENDANT",
            HttpStatus.BAD_REQUEST,
            "Нельзя поместить папку в саму себя или в её подпапку"
    ),
    STORAGE_QUOTA_EXCEEDED(
            "STORAGE_QUOTA_EXCEEDED",
            HttpStatus.INSUFFICIENT_STORAGE,
            "Недостаточно места в хранилище"
    ),
    STORAGE_UNAVAILABLE(
            "STORAGE_UNAVAILABLE",
            HttpStatus.SERVICE_UNAVAILABLE,
            "Хранилище временно недоступно"
    ),
    COPY_FAILED("COPY_FAILED", HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось скопировать объект"),
    INVALID_REQUEST("INVALID_REQUEST", HttpStatus.BAD_REQUEST, "Некорректный запрос");

    private final String code;
    private final HttpStatus status;
    private final String detail;

    ObjectCopyError(String code, HttpStatus status, String detail) {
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
