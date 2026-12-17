package ru.trkpo.cloudstorage.application.filesystem;

public enum NameError {
    NAME_EMPTY("Название не может быть пустым"),
    NAME_TOO_LONG("Название не должно превышать 255 символов"),
    NAME_INVALID_CHARACTER("Недопустимый символ в названии");

    private final String message;

    NameError(String message) {
        this.message = message;
    }

    public String code() {
        return name();
    }

    public String message() {
        return message;
    }
}
