package ru.trkpo.cloudstorage.application.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.SecretKey;

@Component
@RequiredArgsConstructor
public class JwtTokenService {

    private static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofHours(1);
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final SecretKey signingKey;
    private final ClockPort clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public String createAccessToken(UUID userId, UUID sessionId) {
        var issuedAt = clock.now();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("sid", sessionId.toString())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plus(ACCESS_TOKEN_LIFETIME)))
                .signWith(signingKey)
                .compact();
    }

    public AuthenticatedUser parseAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return new AuthenticatedUser(
                UUID.fromString(claims.getSubject()),
                UUID.fromString(claims.get("sid", String.class))
        );
    }

    public String createRefreshToken() {
        var bytes = new byte[REFRESH_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    public String hashRefreshToken(String refreshToken) {
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest(refreshToken.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    public long accessTokenExpiresInSeconds() {
        return ACCESS_TOKEN_LIFETIME.toSeconds();
    }
}
