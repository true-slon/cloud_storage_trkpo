package ru.trkpo.cloudstorage.application.filesystem;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum NameError {
    NAME_EMPTY("Название не может быть пустым"),
    NAME_TOO_LONG("Название не должно превышать 255 символов"),
    NAME_INVALID_CHARACTER("Недопустимый символ в названии");

    private final String message;

    public String code() {
        return name();
    }
}
