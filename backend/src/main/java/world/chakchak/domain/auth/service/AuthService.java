package world.chakchak.domain.auth.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.auth.dto.AuthProvidersResponse;
import world.chakchak.domain.auth.dto.FindEmailResponse;
import world.chakchak.domain.auth.errorcode.AuthErrorCode;
import world.chakchak.domain.user.dto.UserCredentials;
import world.chakchak.domain.user.dto.UserResponse;
import world.chakchak.domain.user.entity.AuthProvider;
import world.chakchak.domain.user.service.UserService;
import world.chakchak.global.error.BusinessException;

/** 가입·로그인·계정 복구 검증. 세션을 다루지 않는다. 세션 저장은 controller가 SessionAuthenticator로 한다. */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserService userService;
    private final EmailVerificationService emailVerificationService;
    private final GoogleOAuthProvider googleOAuthProvider;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;

    public AuthProvidersResponse getAuthProviders() {
        return new AuthProvidersResponse(
                googleOAuthProvider.isEnabled(), emailVerificationService.isRequired());
    }

    @Transactional
    public UserResponse signup(String email, String name, String rawPassword) {
        emailVerificationService.consumeVerifiedSignup(email);
        return userService.register(email, name, passwordEncoder.encode(rawPassword));
    }

    public UserResponse login(String email, String rawPassword) {
        userService
                .findCredentialsByEmail(email)
                .filter(credentials -> credentials.authProvider() != AuthProvider.LOCAL)
                .ifPresent(ignored -> {
                    throw new BusinessException(AuthErrorCode.OAUTH_LOGIN_REQUIRED);
                });

        try {
            Authentication authentication =
                    authenticationManager.authenticate(
                            UsernamePasswordAuthenticationToken.unauthenticated(
                                    email, rawPassword));
            AuthUserDetails user = (AuthUserDetails) authentication.getPrincipal();
            return new UserResponse(
                    user.getUserId(), user.getEmail(), user.getName(), user.getCreatedAt());
        } catch (BadCredentialsException e) {
            // 이메일이 없는 경우와 비밀번호가 틀린 경우 모두 이 예외로 온다. 둘을 구분해서 알려주지 않는다.
            // DB 장애 같은 다른 인증 예외는 잡지 않는다. 잡으면 장애가 "비밀번호 틀림"으로 보이고 error 로그가 남지 않는다.
            throw new BusinessException(AuthErrorCode.LOGIN_FAILED);
        }
    }

    public UserResponse loginWithGoogle(String authorizationCode) {
        GoogleOAuthProvider.GoogleUserProfile profile =
                googleOAuthProvider.fetchUserProfile(authorizationCode);
        if (!profile.emailVerified()) {
            throw new BusinessException(AuthErrorCode.OAUTH_EMAIL_NOT_VERIFIED);
        }
        return userService.findOrRegisterOAuth(
                AuthProvider.GOOGLE, profile.sub(), profile.email(), profile.name());
    }

    @Transactional
    public Long resetPassword(String email, String code, String newRawPassword) {
        emailVerificationService.verifyAndConsumeForPasswordReset(email, code);
        return userService.changePasswordByEmail(email, passwordEncoder.encode(newRawPassword));
    }

    public FindEmailResponse findAccountsByName(String name) {
        return new FindEmailResponse(userService.findMaskedAccountsByName(name));
    }

    public String buildGoogleAuthorizeUrl(String state) {
        return googleOAuthProvider.buildAuthorizeUrl(state);
    }

    public boolean isGoogleOAuthEnabled() {
        return googleOAuthProvider.isEnabled();
    }

    /** OAuth 계정 여부는 비밀번호 유무가 아니라 authProvider로 판별한다. */
    public boolean isOAuthCredentials(UserCredentials credentials) {
        return credentials.authProvider() != AuthProvider.LOCAL;
    }
}
