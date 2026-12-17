package ru.trkpo.cloudstorage.application.auth;

public record RegistrationCommand(
        String email,
        String password,
        String displayName,
        String ipAddress
) {
}
