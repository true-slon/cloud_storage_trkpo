package ru.trkpo.cloudstorage.web.auth;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.infrastructure.config.PasswordEncoderConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

class RegistrationRequestTest {
    @Test
    void measuresUnicodeCodePointsAndAcceptsLongPasswords() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(new RegistrationRequest("a@b.io", "🙂".repeat(7), null))).isNotEmpty();
            assertThat(validator.validate(new RegistrationRequest("a@b.io", "🙂".repeat(8), null))).isEmpty();
            String password = "a".repeat(270_000);
            assertThat(validator.validate(new RegistrationRequest("a@b.io", password, null))).isEmpty();
            var encoder = new PasswordEncoderConfiguration().passwordEncoder();
            String encoded = encoder.encode(password);
            assertThat(encoder.matches(password, encoded)).isTrue();
            assertThat(encoder.matches(password + "b", encoded)).isFalse();
        }
    }
}
