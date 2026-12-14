package world.chakchak.domain.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.auth.entity.EmailVerification;
import world.chakchak.domain.auth.entity.VerificationPurpose;
import world.chakchak.domain.auth.errorcode.AuthErrorCode;
import world.chakchak.domain.auth.repository.EmailVerificationRepository;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.service.UserService;
import world.chakchak.global.error.BusinessException;

@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(EmailVerificationProperties.class)
public class EmailVerificationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailVerificationRepository verificationRepository;
    private final UserService userService;
    private final VerificationMailSender mailSender;
    private final EmailVerificationProperties properties;
    private final Clock clock;

    public boolean isRequired() {
        return properties.required();
    }

    /** 인증 코드를 생성·저장하고 이메일로 발송한다. 메일 발송 실패 시 DB 저장도 롤백된다. */
    @Transactional
    public void sendCode(String email, VerificationPurpose purpose) {
        String normalized = User.normalizeEmail(email);
        if (purpose == VerificationPurpose.SIGNUP) {
            userService.assertEmailAvailableForSignup(normalized);
        } else {
            userService.assertLocalAccountExistsForPasswordReset(normalized);
        }

        String code = generateSixDigitCode();
        LocalDateTime expiresAt = LocalDateTime.now(clock).plus(properties.codeTtl());
        verificationRepository.save(
                EmailVerification.issue(normalized, purpose, hashCode(code), expiresAt));
        mailSender.sendVerificationCode(normalized, purpose, code);
    }

    /** 발송된 6자리 코드를 검증하고 인증 완료 시각을 기록한다. 오답 횟수는 롤백되지 않게 별도 반영된다. */
    @Transactional(noRollbackFor = BusinessException.class)
    public void confirmCode(String email, VerificationPurpose purpose, String code) {
        EmailVerification verification = getLatestVerification(email, purpose);
        LocalDateTime now = LocalDateTime.now(clock);
        validateVerifiable(verification, code, now);
        verification.markVerified(now);
    }

    /** 회원가입 직전에 인증 완료된 이메일인지 확인하고 인증 기록을 사용 처리한다. */
    @Transactional
    public void consumeVerifiedSignup(String email) {
        if (!properties.required()) {
            return;
        }
        String normalized = User.normalizeEmail(email);
        EmailVerification verification =
                verificationRepository
                        .findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
                                normalized, VerificationPurpose.SIGNUP)
                        .orElseThrow(() -> new BusinessException(AuthErrorCode.EMAIL_NOT_VERIFIED));

        LocalDateTime now = LocalDateTime.now(clock);
        if (!verification.isVerified()
                || verification.isUsed()
                || verification.getVerifiedAt().plus(properties.verifiedTtl()).isBefore(now)) {
            throw new BusinessException(AuthErrorCode.EMAIL_NOT_VERIFIED);
        }
        verification.markUsed(now);
    }

    /** 비밀번호 재설정 시 코드를 검증하고 즉시 사용 처리한다. */
    @Transactional(noRollbackFor = BusinessException.class)
    public void verifyAndConsumeForPasswordReset(String email, String code) {
        EmailVerification verification =
                getLatestVerification(email, VerificationPurpose.PASSWORD_RESET);
        LocalDateTime now = LocalDateTime.now(clock);
        validateVerifiable(verification, code, now);
        verification.markUsed(now);
    }

    private EmailVerification getLatestVerification(String email, VerificationPurpose purpose) {
        return verificationRepository
                .findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
                        User.normalizeEmail(email), purpose)
                .orElseThrow(
                        () -> new BusinessException(AuthErrorCode.EMAIL_VERIFICATION_NOT_FOUND));
    }

    private void validateVerifiable(
            EmailVerification verification, String rawCode, LocalDateTime now) {
        if (verification.isUsed()) {
            throw new BusinessException(AuthErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
        }
        if (verification.isExpired(now)) {
            throw new BusinessException(AuthErrorCode.EMAIL_VERIFICATION_EXPIRED);
        }
        if (verification.isAttemptsExhausted(properties.maxAttempts())) {
            throw new BusinessException(AuthErrorCode.EMAIL_VERIFICATION_TOO_MANY_ATTEMPTS);
        }
        String hashedInput = hashCode(rawCode.strip());
        if (!MessageDigest.isEqual(
                verification.getCodeHash().getBytes(StandardCharsets.UTF_8),
                hashedInput.getBytes(StandardCharsets.UTF_8))) {
            verification.recordFailedAttempt();
            if (verification.isAttemptsExhausted(properties.maxAttempts())) {
                throw new BusinessException(AuthErrorCode.EMAIL_VERIFICATION_TOO_MANY_ATTEMPTS);
            }
            throw new BusinessException(AuthErrorCode.EMAIL_VERIFICATION_MISMATCH);
        }
    }

    private String generateSixDigitCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    static String hashCode(String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 알고리즘을 찾을 수 없습니다.", e);
        }
    }
}
