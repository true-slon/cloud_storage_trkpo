package ru.trkpo.cloudstorage.application.auth;

public class AuthException extends RuntimeException {

    private final AuthError error;

    public AuthException(AuthError error) {
        super(error.detail());
        this.error = error;
    }

    public AuthError getError() {
        return error;
    }
}
