package ru.trkpo.cloudstorage.application.preview;

import org.springframework.http.HttpStatus;

public enum PreviewError {
    FILE_NOT_FOUND("FILE_NOT_FOUND", HttpStatus.NOT_FOUND, "Файл не найден"),
    PREVIEW_NOT_READY("PREVIEW_NOT_READY", HttpStatus.CONFLICT, "Превью ещё не готово"),
    UNSUPPORTED_TYPE("UNSUPPORTED_TYPE", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Просмотр этого типа файла не поддерживается"),
    RANGE_NOT_SATISFIABLE(
            "RANGE_NOT_SATISFIABLE",
            HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE,
            "Запрошенный диапазон байтов недопустим"
    ),
    STORAGE_UNAVAILABLE(
            "STORAGE_UNAVAILABLE",
            HttpStatus.SERVICE_UNAVAILABLE,
            "Хранилище временно недоступно"
    );

    private final String code;
    private final HttpStatus status;
    private final String detail;

    PreviewError(String code, HttpStatus status, String detail) {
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
