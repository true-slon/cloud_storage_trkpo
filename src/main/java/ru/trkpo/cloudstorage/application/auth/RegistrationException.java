package ru.trkpo.cloudstorage.application.auth;

import lombok.Getter;

@Getter
public class RegistrationException extends RuntimeException {

    private final RegistrationError error;

    public RegistrationException(RegistrationError error) {
        super(error.detail());
        this.error = error;
    }
}
