package ru.trkpo.cloudstorage.web.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.CodePointLength;

public record RegistrationRequest(
        @NotBlank
        @Pattern(regexp = "[^\\p{Z}\\p{Cc}\\uFEFF@]++@[^\\p{Z}\\p{Cc}\\uFEFF@.]++(?:\\.[^\\p{Z}\\p{Cc}\\uFEFF@.]++)++")
        String email,
        @NotBlank
        @CodePointLength(min = 8)
        String password,
        @Size(max = 100)
        String displayName
) {
}
