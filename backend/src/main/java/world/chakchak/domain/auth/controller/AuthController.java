package world.chakchak.domain.auth.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import world.chakchak.domain.auth.dto.AuthProvidersResponse;
import world.chakchak.domain.auth.dto.ConfirmVerificationRequest;
import world.chakchak.domain.auth.dto.FindEmailRequest;
import world.chakchak.domain.auth.dto.FindEmailResponse;
import world.chakchak.domain.auth.dto.LoginRequest;
import world.chakchak.domain.auth.dto.PasswordResetConfirmRequest;
import world.chakchak.domain.auth.dto.SendVerificationRequest;
import world.chakchak.domain.auth.dto.SignupRequest;
import world.chakchak.domain.auth.service.AuthService;
import world.chakchak.domain.auth.service.EmailVerificationService;
import world.chakchak.domain.changelog.service.RoomEventBroadcaster;
import world.chakchak.domain.user.dto.UserResponse;
import world.chakchak.global.ratelimit.RateLimit;
import world.chakchak.global.ratelimit.RateLimitKey;
import world.chakchak.global.response.ApiResponse;
import world.chakchak.global.security.LoginUser;
import world.chakchak.global.security.SessionAuthenticator;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "인증", description = "회원가입, 이메일 인증, 로그인, 로그아웃, 계정 찾기 API")
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerificationService;
    private final SessionAuthenticator sessionAuthenticator;
    private final RoomEventBroadcaster roomEventBroadcaster;

    @Operation(summary = "인증 수단 활성화 여부 조회", description = "Google OAuth 및 이메일 인증 필수 여부를 반환한다.")
    @GetMapping("/providers")
    public ResponseEntity<ApiResponse<AuthProvidersResponse>> providers() {
        return ResponseEntity.ok(
                ApiResponse.success("AUTH_PROVIDERS", authService.getAuthProviders()));
    }

    @Operation(summary = "이메일 인증 코드 발송", description = "회원가입 또는 비밀번호 재설정을 위한 6자리 인증 코드를 이메일로 보낸다.")
    @RateLimit(key = RateLimitKey.IP, limit = 10, perSeconds = 600)
    @PostMapping("/email-verifications")
    public ResponseEntity<ApiResponse<Void>> sendVerificationCode(
            @Valid @RequestBody SendVerificationRequest request) {
        emailVerificationService.sendCode(request.email(), request.purpose());
        return ResponseEntity.ok(
                ApiResponse.success("VERIFICATION_CODE_SENT", "인증 코드를 이메일로 보냈어요.", null));
    }

    @Operation(summary = "이메일 인증 코드 확인", description = "발송된 6자리 인증 코드를 검증한다.")
    @RateLimit(key = RateLimitKey.IP, limit = 20, perSeconds = 600)
    @PostMapping("/email-verifications/confirm")
    public ResponseEntity<ApiResponse<Void>> confirmVerificationCode(
            @Valid @RequestBody ConfirmVerificationRequest request) {
        emailVerificationService.confirmCode(request.email(), request.purpose(), request.code());
        return ResponseEntity.ok(ApiResponse.success("EMAIL_VERIFIED", "이메일 인증이 완료되었어요.", null));
    }

    /** 가입만 한다. 로그인 상태가 되지 않으므로 가입 후 로그인을 따로 해야 한다. */
    @Operation(
            summary = "회원가입",
            description =
                    "이메일, 이름, 비밀번호를 입력받아 회원가입을 진행한다. "
                            + "회원가입만 수행하며 로그인 상태가 되지 않으므로 "
                            + "가입 후 별도로 로그인해야 한다.")
    @RateLimit(key = RateLimitKey.IP, limit = 50, perSeconds = 3600)
    @PostMapping("/signup")
    public ResponseEntity<ApiResponse<UserResponse>> signup(
            @Valid @RequestBody SignupRequest request) {
        UserResponse user = authService.signup(request.email(), request.name(), request.password());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("USER_CREATED", "회원가입이 완료되었습니다.", user));
    }

    @Operation(
            summary = "로그인",
            description = "이메일과 비밀번호를 검증하여 로그인을 진행한다. " + "로그인 성공 시 세션을 생성하고 사용자 정보를 반환한다.")
    @RateLimit(key = RateLimitKey.IP, limit = 60, perSeconds = 60)
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<UserResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        UserResponse user = authService.login(request.email(), request.password());
        sessionAuthenticator.login(
                new LoginUser(user.userId(), user.email()), httpRequest, httpResponse);
        return ResponseEntity.ok(ApiResponse.success("LOGIN_SUCCESS", user));
    }

    @Operation(summary = "비밀번호 재설정", description = "이메일 인증 코드를 검증하고 새 비밀번호로 변경한다.")
    @RateLimit(key = RateLimitKey.IP, limit = 10, perSeconds = 600)
    @PostMapping("/password-reset/confirm")
    public ResponseEntity<ApiResponse<Void>> confirmPasswordReset(
            @Valid @RequestBody PasswordResetConfirmRequest request) {
        Long userId =
                authService.resetPassword(request.email(), request.code(), request.newPassword());
        roomEventBroadcaster.closeUserConnections(userId);
        return ResponseEntity.ok(
                ApiResponse.success("PASSWORD_RESET_COMPLETED", "비밀번호를 변경했어요. 다시 로그인해 주세요.", null));
    }

    @Operation(summary = "아이디(이메일) 찾기", description = "이름으로 가입된 계정의 마스킹된 이메일과 가입 방식을 조회한다.")
    @RateLimit(key = RateLimitKey.IP, limit = 15, perSeconds = 300)
    @PostMapping("/find-email")
    public ResponseEntity<ApiResponse<FindEmailResponse>> findEmail(
            @Valid @RequestBody FindEmailRequest request) {
        FindEmailResponse response = authService.findAccountsByName(request.name());
        return ResponseEntity.ok(ApiResponse.success("EMAIL_FOUND", response));
    }

    /** 이미 로그아웃된 상태(세션 만료 포함)에서 호출해도 204로 응답한다. */
    @Operation(
            summary = "로그아웃",
            description =
                    "현재 로그인된 사용자의 세션을 종료한다. "
                            + "사용자의 실시간 변경 로그 구독 연결도 종료한다. "
                            + "이미 로그아웃되었거나 세션이 만료된 상태에서도 "
                            + "204 No Content로 응답한다.")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse,
            @AuthenticationPrincipal LoginUser loginUser) {
        if (loginUser != null) {
            roomEventBroadcaster.closeUserConnections(loginUser.userId());
        }
        sessionAuthenticator.logout(httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }
}
