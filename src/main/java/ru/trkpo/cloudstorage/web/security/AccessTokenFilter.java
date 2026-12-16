package ru.trkpo.cloudstorage.web.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.auth.AuthError;
import ru.trkpo.cloudstorage.application.auth.AuthException;
import ru.trkpo.cloudstorage.application.auth.AuthService;
import ru.trkpo.cloudstorage.application.auth.AuthenticatedUser;
import ru.trkpo.cloudstorage.application.auth.JwtTokenService;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.CachePortException;
import ru.trkpo.cloudstorage.web.api.ApiProblem;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
public class AccessTokenFilter extends OncePerRequestFilter {

    public static final String AUTHENTICATED_USER_ID = AccessTokenFilter.class.getName() + ".userId";

    private final JwtTokenService tokenService;
    private final CachePort cachePort;
    private final AuthService authService;
    private final ObjectMapper objectMapper;
    private final OperationLogService operationLogService;

    public AccessTokenFilter(
            JwtTokenService tokenService,
            CachePort cachePort,
            AuthService authService,
            ObjectMapper objectMapper,
            OperationLogService operationLogService
    ) {
        this.tokenService = tokenService;
        this.cachePort = cachePort;
        this.authService = authService;
        this.objectMapper = objectMapper;
        this.operationLogService = operationLogService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.startsWith("/actuator/")
                || path.equals("/app/v1/auth/register") && "POST".equals(request.getMethod())
                || path.equals("/app/v1/auth/login") && "POST".equals(request.getMethod())
                || path.equals("/app/v1/auth/refresh") && "POST".equals(request.getMethod())
                || path.startsWith("/app/v4/public/share/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            unauthorized(request, response);
            return;
        }

        try {
            AuthenticatedUser user = tokenService.parseAccessToken(authorization.substring(7));
            try {
                if (cachePort.get(JwtTokenService.revokedSessionKey(user.sessionId())).isPresent()) {
                    unauthorized(request, response);
                    return;
                }
            } catch (CachePortException exception) {
                authService.validateAccessSession(user.userId(), user.sessionId());
            }
            request.setAttribute(AUTHENTICATED_USER_ID, user.userId());
        } catch (JwtException | IllegalArgumentException | AuthException exception) {
            unauthorized(request, response);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private void unauthorized(HttpServletRequest request, HttpServletResponse response) throws IOException {
        var error = AuthError.UNAUTHORIZED;
        operationLogService.recordFailure(
                new OperationContext(null, "AUTHENTICATION", null, null, request.getRemoteAddr()),
                error.detail()
        );
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), new ApiProblem(
                "about:blank",
                "Unauthorized",
                HttpServletResponse.SC_UNAUTHORIZED,
                error.detail(),
                error.code()
        ));
    }
}
