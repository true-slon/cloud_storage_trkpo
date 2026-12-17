package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.http.HttpStatus;

public enum UploadError {
    FILE_TOO_LARGE(
            "FILE_TOO_LARGE",
            HttpStatus.PAYLOAD_TOO_LARGE,
            "Размер файла превышает 4 ГБ"
    ),
    NO_FILES("NO_FILES", HttpStatus.BAD_REQUEST, "Не выбраны файлы"),
    BATCH_TOO_LARGE(
            "BATCH_TOO_LARGE",
            HttpStatus.PAYLOAD_TOO_LARGE,
            "Суммарный размер файлов превышает допустимый лимит"
    ),
    INVALID_BATCH("INVALID_BATCH", HttpStatus.BAD_REQUEST, "Некорректный набор файлов"),
    NAME_EMPTY("NAME_EMPTY", HttpStatus.BAD_REQUEST, "Название файла не может быть пустым"),
    NAME_TOO_LONG(
            "NAME_TOO_LONG",
            HttpStatus.BAD_REQUEST,
            "Название файла не должно превышать 255 символов"
    ),
    NAME_INVALID("NAME_INVALID", HttpStatus.BAD_REQUEST, "Недопустимое название файла"),
    NAME_CONFLICT(
            "NAME_CONFLICT",
            HttpStatus.CONFLICT,
            "Объект с таким названием уже существует"
    ),
    TARGET_FOLDER_NOT_FOUND(
            "TARGET_FOLDER_NOT_FOUND",
            HttpStatus.NOT_FOUND,
            "Папка назначения не найдена"
    ),
    ACCESS_DENIED("ACCESS_DENIED", HttpStatus.FORBIDDEN, "Нет доступа к папке назначения"),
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
    FILE_READ_FAILED(
            "FILE_READ_FAILED",
            HttpStatus.INTERNAL_SERVER_ERROR,
            "Не удалось прочитать файл"
    );

    private final String code;
    private final HttpStatus status;
    private final String detail;

    UploadError(String code, HttpStatus status, String detail) {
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
