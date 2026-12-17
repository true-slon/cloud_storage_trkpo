package ru.trkpo.cloudstorage.application.trash;

import org.springframework.http.HttpStatus;

public enum TrashError {
    EMPTY_SELECTION("EMPTY_SELECTION", HttpStatus.BAD_REQUEST, "Не выбраны объекты для удаления"),
    INVALID_REQUEST("INVALID_REQUEST", HttpStatus.BAD_REQUEST, "Некорректный запрос"),
    OBJECT_NOT_FOUND(
            "OBJECT_NOT_FOUND",
            HttpStatus.NOT_FOUND,
            "Объект не найден. Возможно, он был удалён"
    ),
    FILE_NOT_FOUND("FILE_NOT_FOUND", HttpStatus.NOT_FOUND, "Файл не найден"),
    FOLDER_NOT_FOUND("FOLDER_NOT_FOUND", HttpStatus.NOT_FOUND, "Папка не найдена"),
    TRASH_ENTRY_NOT_FOUND("TRASH_ENTRY_NOT_FOUND", HttpStatus.NOT_FOUND, "Объект в корзине не найден"),
    ACCESS_DENIED("ACCESS_DENIED", HttpStatus.FORBIDDEN, "Нет доступа к объекту"),
    STORAGE_UNAVAILABLE(
            "STORAGE_UNAVAILABLE",
            HttpStatus.SERVICE_UNAVAILABLE,
            "Хранилище временно недоступно"
    );

    private final String code;
    private final HttpStatus status;
    private final String detail;

    TrashError(String code, HttpStatus status, String detail) {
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
