package world.chakchak.domain.auth.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import world.chakchak.domain.auth.errorcode.AuthErrorCode;
import world.chakchak.domain.auth.service.AuthService;
import world.chakchak.domain.user.dto.UserResponse;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.security.LoginUser;
import world.chakchak.global.security.SessionAuthenticator;

@RestController
@RequestMapping("/api/auth/oauth2")
@RequiredArgsConstructor
@Tag(name = "소셜 로그인", description = "Google OAuth 2.0 로그인 API")
public class GoogleOAuthController {

    private static final String SESSION_OAUTH_STATE = "CHAKCHAK_OAUTH_STATE";
    private static final String SESSION_OAUTH_NEXT = "CHAKCHAK_OAUTH_NEXT";
    private static final String DEFAULT_NEXT = "/rooms";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthService authService;
    private final SessionAuthenticator sessionAuthenticator;

    @Operation(
            summary = "Google OAuth 로그인 시작",
            description = "state를 세션에 저장하고 Google 인증 화면으로 이동한다.")
    @GetMapping("/google")
    public ResponseEntity<Void> startGoogleLogin(
            @RequestParam(required = false) String next, HttpServletRequest httpRequest) {
        if (!authService.isGoogleOAuthEnabled()) {
            return redirectTo("/login?oauthError=" + AuthErrorCode.OAUTH_NOT_CONFIGURED.name());
        }
        String state = generateState();
        HttpSession session = httpRequest.getSession(true);
        session.setAttribute(SESSION_OAUTH_STATE, state);
        session.setAttribute(SESSION_OAUTH_NEXT, sanitizeNext(next));

        String authorizeUrl = authService.buildGoogleAuthorizeUrl(state);
        return redirectTo(authorizeUrl);
    }

    @Operation(
            summary = "Google OAuth 콜백",
            description = "Google 인가 코드를 교환해 로그인 세션을 만들고 원래 이동하려던 화면으로 리다이렉트한다.")
    @GetMapping("/google/callback")
    public ResponseEntity<Void> googleCallback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        HttpSession session = httpRequest.getSession(false);
        String expectedState =
                session == null ? null : (String) session.getAttribute(SESSION_OAUTH_STATE);
        String next =
                sanitizeNext(
                        session == null ? null : (String) session.getAttribute(SESSION_OAUTH_NEXT));
        if (session != null) {
            session.removeAttribute(SESSION_OAUTH_STATE);
            session.removeAttribute(SESSION_OAUTH_NEXT);
        }

        if (error != null && !error.isBlank()) {
            return redirectTo(loginErrorUrl(AuthErrorCode.OAUTH_PROVIDER_ERROR.name(), next));
        }
        if (code == null
                || code.isBlank()
                || state == null
                || expectedState == null
                || !MessageDigest.isEqual(
                        expectedState.getBytes(StandardCharsets.UTF_8),
                        state.getBytes(StandardCharsets.UTF_8))) {
            return redirectTo(loginErrorUrl(AuthErrorCode.OAUTH_INVALID_STATE.name(), next));
        }

        try {
            UserResponse user = authService.loginWithGoogle(code);
            sessionAuthenticator.login(
                    new LoginUser(user.userId(), user.email()), httpRequest, httpResponse);
            return redirectTo(next);
        } catch (BusinessException e) {
            return redirectTo(loginErrorUrl(e.getErrorCode().name(), next));
        }
    }

    private String generateState() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sanitizeNext(String next) {
        if (next == null || next.isBlank()) {
            return DEFAULT_NEXT;
        }
        String trimmed = next.strip();
        if (!trimmed.startsWith("/")
                || trimmed.startsWith("//")
                || trimmed.contains("\\")
                || trimmed.contains("\r")
                || trimmed.contains("\n")) {
            return DEFAULT_NEXT;
        }
        return trimmed;
    }

    private String loginErrorUrl(String errorCode, String next) {
        return "/login?oauthError="
                + URLEncoder.encode(errorCode, StandardCharsets.UTF_8)
                + "&next="
                + URLEncoder.encode(next, StandardCharsets.UTF_8);
    }

    private ResponseEntity<Void> redirectTo(String location) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, URI.create(location).toString())
                .build();
    }
}
