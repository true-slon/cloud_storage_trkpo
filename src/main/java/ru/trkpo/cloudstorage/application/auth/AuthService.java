package ru.trkpo.cloudstorage.application.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.storage.SessionStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.UserSessionEntity;

import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Duration SESSION_IDLE_TIMEOUT = Duration.ofDays(30);
    private static final int USER_AGENT_MAX_LENGTH = 512;

    private final UserStorage userStorage;
    private final SessionStorage sessionStorage;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService tokenService;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;

    @Transactional
    public AuthTokenResponse login(String email, String password, String ipAddress, String userAgent) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            throw new AuthException(AuthError.INVALID_CREDENTIALS);
        }
        var user = userStorage.findByEmail(email.strip())
                .filter(account -> passwordEncoder.matches(password, account.getPasswordHash()))
                .orElseThrow(() -> new AuthException(AuthError.INVALID_CREDENTIALS));

        var now = clock.now();
        var sessionId = idGenerator.nextId();
        var refreshToken = tokenService.createRefreshToken();
        var session = new UserSessionEntity(
                sessionId,
                user,
                tokenService.hashRefreshToken(refreshToken),
                ipAddress,
                truncateUserAgent(userAgent),
                now,
                now,
                now.plus(SESSION_IDLE_TIMEOUT)
        );
        sessionStorage.save(session);

        operationLogService.recordSuccess(new OperationContext(
                user.getId(),
                "USER_LOGIN",
                "SESSION",
                sessionId,
                ipAddress
        ));
        return tokenResponse(user.getId(), sessionId, refreshToken);
    }

    @Transactional
    public AuthTokenResponse refresh(String refreshToken, String ipAddress) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new AuthException(AuthError.UNAUTHORIZED);
        }
        var session = sessionStorage.lockByTokenHash(tokenService.hashRefreshToken(refreshToken))
                .filter(candidate -> candidate.getRevokedAt() == null)
                .orElseThrow(() -> new AuthException(AuthError.UNAUTHORIZED));

        var now = clock.now();
        if (!now.isBefore(session.getExpiresAt())
                || !now.isBefore(session.getLastActivityAt().plus(SESSION_IDLE_TIMEOUT))) {
            throw new AuthException(AuthError.UNAUTHORIZED);
        }

        session.renew(now, now.plus(SESSION_IDLE_TIMEOUT));
        sessionStorage.save(session);
        var user = session.getUser();
        operationLogService.recordSuccess(new OperationContext(
                user.getId(),
                "USER_REFRESH",
                "SESSION",
                session.getId(),
                ipAddress
        ));
        return tokenResponse(user.getId(), session.getId(), refreshToken);
    }

    @Transactional
    public void logout(String refreshToken, String authenticatedUserId, String ipAddress) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new AuthException(AuthError.UNAUTHORIZED);
        }
        var session = sessionStorage.lockByTokenHash(tokenService.hashRefreshToken(refreshToken))
                .filter(candidate -> candidate.getRevokedAt() == null)
                .orElseThrow(() -> new AuthException(AuthError.UNAUTHORIZED));
        if (!session.getUser().getId().toString().equals(authenticatedUserId)) {
            throw new AuthException(AuthError.UNAUTHORIZED);
        }

        session.revoke(clock.now());
        sessionStorage.save(session);
        operationLogService.recordSuccess(new OperationContext(
                session.getUser().getId(),
                "USER_LOGOUT",
                "SESSION",
                session.getId(),
                ipAddress
        ));
    }

    @Transactional
    public UserProfile profile(String userId, String ipAddress) {
        UUID id;
        try {
            id = UUID.fromString(userId);
        } catch (IllegalArgumentException exception) {
            throw new AuthException(AuthError.UNAUTHORIZED);
        }
        var user = userStorage.find(id)
                .orElseThrow(() -> new AuthException(AuthError.UNAUTHORIZED));
        operationLogService.recordSuccess(new OperationContext(
                user.getId(),
                "USER_ME",
                "USER",
                user.getId(),
                ipAddress
        ));
        return new UserProfile(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getStorageUsedBytes(),
                user.getStorageLimitBytes(),
                user.getCreatedAt()
        );
    }

    private AuthTokenResponse tokenResponse(
            UUID userId,
            UUID sessionId,
            String refreshToken
    ) {
        return new AuthTokenResponse(
                tokenService.createAccessToken(userId, sessionId),
                refreshToken,
                sessionId,
                "Bearer",
                tokenService.accessTokenExpiresInSeconds()
        );
    }

    private static String truncateUserAgent(String userAgent) {
        return userAgent == null || userAgent.length() <= USER_AGENT_MAX_LENGTH
                ? userAgent
                : userAgent.substring(0, USER_AGENT_MAX_LENGTH);
    }
}
