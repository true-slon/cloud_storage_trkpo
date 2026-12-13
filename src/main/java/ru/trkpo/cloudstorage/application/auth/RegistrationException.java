package ru.trkpo.cloudstorage.application.auth;

public class RegistrationException extends RuntimeException {

    private final RegistrationError error;

    public RegistrationException(RegistrationError error) {
        super(error.detail());
        this.error = error;
    }

    public RegistrationError getError() {
        return error;
    }
}
