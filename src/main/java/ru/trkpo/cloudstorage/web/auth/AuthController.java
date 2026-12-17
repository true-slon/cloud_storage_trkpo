package ru.trkpo.cloudstorage.web.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.auth.AuthTokenResponse;
import ru.trkpo.cloudstorage.application.auth.AuthError;
import ru.trkpo.cloudstorage.application.auth.AuthException;
import ru.trkpo.cloudstorage.application.auth.AuthService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/app/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public AuthTokenResponse login(
            @RequestBody LoginRequest request,
            HttpServletRequest servletRequest
    ) {
        if (request == null) {
            throw new AuthException(AuthError.INVALID_CREDENTIALS);
        }
        return authService.login(
                request.email(),
                request.password(),
                servletRequest.getRemoteAddr(),
                servletRequest.getHeader("User-Agent")
        );
    }

    @PostMapping("/refresh")
    public AuthTokenResponse refresh(
            @RequestBody RefreshRequest request,
            HttpServletRequest servletRequest
    ) {
        return authService.refresh(
                request == null ? null : request.refreshToken(),
                servletRequest.getRemoteAddr()
        );
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            @RequestHeader("X-Refresh-Token") String refreshToken,
            HttpServletRequest servletRequest
    ) {
        var userId = (UUID) servletRequest.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
        authService.logout(refreshToken, userId.toString(), servletRequest.getRemoteAddr());
    }

    @GetMapping("/me")
    public UserProfileResponse profile(HttpServletRequest servletRequest) {
        var userId = (UUID) servletRequest.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
        return UserProfileResponse.from(authService.profile(userId.toString(), servletRequest.getRemoteAddr()));
    }
}
