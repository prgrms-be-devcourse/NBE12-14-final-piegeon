package world.chakchak.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.auth.entity.VerificationPurpose;
import world.chakchak.domain.auth.service.GoogleOAuthProvider;
import world.chakchak.domain.auth.service.VerificationMailSender;

/** 이메일 인증 필수 가입, Google OAuth 교차 가입 차단, 아이디 찾기, 비밀번호 재설정의 전체 HTTP 흐름을 검증한다. */
@IntegrationTest
@TestPropertySource(properties = "app.auth.email-verification.required=true")
class AuthEmailOAuthRecoveryIntegrationTest {

    private static final String PASSWORD = "password123!";
    private static final String NEW_PASSWORD = "newPassword456@";

    @LocalServerPort private int port;

    @MockitoBean private VerificationMailSender mailSender;

    @MockitoBean private GoogleOAuthProvider googleOAuthProvider;

    private final HttpClient client =
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @Test
    @DisplayName("이메일 인증 없이 가입하면 400 EMAIL_NOT_VERIFIED, 인증 후에는 201로 가입되고 같은 이메일의 OAuth 가입은 차단된다")
    void emailVerificationSignupAndOAuthCrossBlock() throws Exception {
        String email = uniqueEmail();
        String name = "로컬유저-" + UUID.randomUUID().toString().substring(0, 6);

        // 1. 인증 없이 가입 시도 → 400 EMAIL_NOT_VERIFIED
        HttpResponse<String> blocked =
                postJson("/api/auth/signup", signupBody(email, name, PASSWORD), null);
        assertThat(blocked.statusCode()).isEqualTo(400);
        assertThat(blocked.body()).contains("EMAIL_NOT_VERIFIED");

        // 2. 인증 코드 발송 → 확인 → 가입 성공
        String code = captureVerificationCode(email, VerificationPurpose.SIGNUP);
        HttpResponse<String> confirm =
                postJson(
                        "/api/auth/email-verifications/confirm",
                        """
                        {"email": "%s", "purpose": "SIGNUP", "code": "%s"}
                        """
                                .formatted(email, code),
                        null);
        assertThat(confirm.statusCode()).isEqualTo(200);

        HttpResponse<String> signup =
                postJson("/api/auth/signup", signupBody(email, name, PASSWORD), null);
        assertThat(signup.statusCode()).isEqualTo(201);

        // 3. 기존 일반 가입자 이메일로 Google OAuth 가입 시도 → 차단 리다이렉트
        HttpResponse<String> oauthCallback =
                performGoogleOAuthFlow("google-sub-conflict-" + UUID.randomUUID(), email, name);
        assertThat(oauthCallback.statusCode()).isEqualTo(302);
        assertThat(oauthCallback.headers().firstValue("Location").orElse(""))
                .contains("oauthError=EMAIL_ALREADY_REGISTERED_LOCAL");
    }

    @Test
    @DisplayName("Google OAuth로 가입한 이메일은 일반 회원가입·일반 로그인·비밀번호 재설정이 모두 차단된다")
    void oauthSignupBlocksLocalSignupLoginAndPasswordReset() throws Exception {
        String email = uniqueEmail();
        String name = "소셜유저-" + UUID.randomUUID().toString().substring(0, 6);
        String sub = "google-sub-" + UUID.randomUUID();

        // 1. Google OAuth 신규 가입 + 자동 세션 로그인
        HttpResponse<String> callback = performGoogleOAuthFlow(sub, email, name);
        assertThat(callback.statusCode()).isEqualTo(302);
        assertThat(callback.headers().firstValue("Location").orElse("")).isEqualTo("/rooms");
        String sessionCookie = cookieOf(callback, "SESSION").orElseThrow();

        HttpResponse<String> me = get("/api/users/me", sessionCookie);
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains(email);

        // 2. 같은 이메일로 인증 코드 발송(일반 가입) → 409 EMAIL_ALREADY_REGISTERED_OAUTH
        HttpResponse<String> sendCode =
                postJson(
                        "/api/auth/email-verifications",
                        """
                        {"email": "%s", "purpose": "SIGNUP"}
                        """
                                .formatted(email),
                        null);
        assertThat(sendCode.statusCode()).isEqualTo(409);
        assertThat(sendCode.body()).contains("EMAIL_ALREADY_REGISTERED_OAUTH");

        // 3. 같은 이메일로 일반 로그인 시도 → 400 OAUTH_LOGIN_REQUIRED
        HttpResponse<String> localLogin =
                postJson(
                        "/api/auth/login",
                        """
                        {"email": "%s", "password": "%s"}
                        """
                                .formatted(email, PASSWORD),
                        null);
        assertThat(localLogin.statusCode()).isEqualTo(400);
        assertThat(localLogin.body()).contains("OAUTH_LOGIN_REQUIRED");

        // 4. 같은 이메일로 비밀번호 재설정 요청 → 400 OAUTH_PASSWORD_CHANGE_NOT_ALLOWED
        HttpResponse<String> resetRequest =
                postJson(
                        "/api/auth/email-verifications",
                        """
                        {"email": "%s", "purpose": "PASSWORD_RESET"}
                        """
                                .formatted(email),
                        null);
        assertThat(resetRequest.statusCode()).isEqualTo(400);
        assertThat(resetRequest.body()).contains("OAUTH_PASSWORD_CHANGE_NOT_ALLOWED");
    }

    @Test
    @DisplayName("아이디 찾기와 비밀번호 재설정이 정상 동작하고 새 비밀번호로 로그인할 수 있다")
    void findEmailAndResetPassword() throws Exception {
        String email = uniqueEmail();
        String name = "복구유저-" + UUID.randomUUID().toString().substring(0, 6);

        // 가입
        String signupCode = captureVerificationCode(email, VerificationPurpose.SIGNUP);
        postJson(
                "/api/auth/email-verifications/confirm",
                """
                {"email": "%s", "purpose": "SIGNUP", "code": "%s"}
                """
                        .formatted(email, signupCode),
                null);
        assertThat(
                        postJson("/api/auth/signup", signupBody(email, name, PASSWORD), null)
                                .statusCode())
                .isEqualTo(201);

        // 아이디(이메일) 찾기
        HttpResponse<String> found =
                postJson(
                        "/api/auth/find-email",
                        """
                        {"name": "%s"}
                        """
                                .formatted(name),
                        null);
        assertThat(found.statusCode()).isEqualTo(200);
        assertThat(found.body()).contains("us***@test.com").contains("LOCAL");

        // 비밀번호 재설정
        String resetCode = captureVerificationCode(email, VerificationPurpose.PASSWORD_RESET);
        HttpResponse<String> reset =
                postJson(
                        "/api/auth/password-reset/confirm",
                        """
                        {"email": "%s", "code": "%s", "newPassword": "%s"}
                        """
                                .formatted(email, resetCode, NEW_PASSWORD),
                        null);
        assertThat(reset.statusCode()).isEqualTo(200);

        // 이전 비밀번호 실패, 새 비밀번호 성공
        HttpResponse<String> oldLogin =
                postJson(
                        "/api/auth/login",
                        """
                        {"email": "%s", "password": "%s"}
                        """
                                .formatted(email, PASSWORD),
                        null);
        assertThat(oldLogin.statusCode()).isEqualTo(401);

        HttpResponse<String> newLogin =
                postJson(
                        "/api/auth/login",
                        """
                        {"email": "%s", "password": "%s"}
                        """
                                .formatted(email, NEW_PASSWORD),
                        null);
        assertThat(newLogin.statusCode()).isEqualTo(200);
    }

    private String captureVerificationCode(String email, VerificationPurpose purpose)
            throws Exception {
        AtomicReference<String> captured = new AtomicReference<>();
        doAnswer(
                        invocation -> {
                            captured.set(invocation.getArgument(2));
                            return null;
                        })
                .when(mailSender)
                .sendVerificationCode(eq(email), eq(purpose), any());

        HttpResponse<String> response =
                postJson(
                        "/api/auth/email-verifications",
                        """
                        {"email": "%s", "purpose": "%s"}
                        """
                                .formatted(email, purpose.name()),
                        null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(captured.get()).matches("\\d{6}");
        return captured.get();
    }

    private HttpResponse<String> performGoogleOAuthFlow(String sub, String email, String name)
            throws Exception {
        given(googleOAuthProvider.isEnabled()).willReturn(true);
        given(googleOAuthProvider.buildAuthorizeUrl(any()))
                .willAnswer(inv ->
                        "https://accounts.google.com/o/oauth2/v2/auth?state=" + inv.getArgument(0));
        given(googleOAuthProvider.fetchUserProfile("valid-auth-code"))
                .willReturn(new GoogleOAuthProvider.GoogleUserProfile(sub, email, true, name));

        HttpResponse<String> start = get("/api/auth/oauth2/google?next=/rooms", null);
        assertThat(start.statusCode()).isEqualTo(302);
        String location = start.headers().firstValue("Location").orElseThrow();
        String state =
                URLDecoder.decode(
                        location.substring(location.indexOf("state=") + 6), StandardCharsets.UTF_8);
        String sessionCookie = cookieOf(start, "SESSION").orElseThrow();

        return get(
                "/api/auth/oauth2/google/callback?code=valid-auth-code&state=" + state,
                sessionCookie);
    }

    private HttpResponse<String> postJson(String path, String body, String sessionCookie)
            throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
        if (sessionCookie != null) {
            builder.header("Cookie", sessionCookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String sessionCookie) throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (sessionCookie != null) {
            builder.header("Cookie", sessionCookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Optional<String> cookieOf(HttpResponse<String> response, String name) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(setCookie -> setCookie.startsWith(name + "="))
                .map(setCookie -> setCookie.split(";", 2)[0])
                .findFirst();
    }

    private String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@test.com";
    }

    private String signupBody(String email, String name, String password) {
        return """
        {"email": "%s", "name": "%s", "password": "%s"}
        """
                .formatted(email, name, password);
    }
}
