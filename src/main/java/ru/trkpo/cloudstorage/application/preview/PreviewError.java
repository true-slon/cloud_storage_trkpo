package ru.trkpo.cloudstorage.application.preview;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.springframework.http.HttpStatus;
import ru.trkpo.cloudstorage.application.ApplicationError;

@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum PreviewError implements ApplicationError {
    FILE_NOT_FOUND("FILE_NOT_FOUND", HttpStatus.NOT_FOUND, "Объект не найден. Возможно, он был удалён"),
    PREVIEW_NOT_READY("PREVIEW_NOT_READY", HttpStatus.CONFLICT, "Превью ещё не готово"),
    PREVIEW_GENERATION_FAILED(
            "PREVIEW_GENERATION_FAILED",
            HttpStatus.UNPROCESSABLE_ENTITY,
            "Не удалось создать предпросмотр"
    ),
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
}
