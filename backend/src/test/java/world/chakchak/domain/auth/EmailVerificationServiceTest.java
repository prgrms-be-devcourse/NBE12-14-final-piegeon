package world.chakchak.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import world.chakchak.domain.auth.entity.EmailVerification;
import world.chakchak.domain.auth.entity.VerificationPurpose;
import world.chakchak.domain.auth.errorcode.AuthErrorCode;
import world.chakchak.domain.auth.repository.EmailVerificationRepository;
import world.chakchak.domain.auth.service.EmailVerificationProperties;
import world.chakchak.domain.auth.service.EmailVerificationService;
import world.chakchak.domain.auth.service.VerificationMailSender;
import world.chakchak.domain.user.service.UserService;
import world.chakchak.global.error.BusinessException;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-12T06:00:00Z");

    @Mock private EmailVerificationRepository repository;
    @Mock private UserService userService;
    @Mock private VerificationMailSender mailSender;

    private EmailVerificationService service;
    private Clock clock;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(FIXED_INSTANT, SEOUL);
        EmailVerificationProperties props =
                new EmailVerificationProperties(
                        true, Duration.ofMinutes(10), Duration.ofMinutes(30), 5);
        service = new EmailVerificationService(repository, userService, mailSender, props, clock);
    }

    @Nested
    class ConfirmCode {

        @Nested
        class Success {

            @Test
            @DisplayName("발송된 6자리 코드를 입력하면 인증 완료 시각이 기록된다")
            void confirmsValidCode() {
                ArgumentCaptor<EmailVerification> savedCaptor =
                        ArgumentCaptor.forClass(EmailVerification.class);
                ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);

                service.sendCode("user@example.com", VerificationPurpose.SIGNUP);

                verify(repository).save(savedCaptor.capture());
                verify(mailSender)
                        .sendVerificationCode(
                                eq("user@example.com"),
                                eq(VerificationPurpose.SIGNUP),
                                codeCaptor.capture());

                EmailVerification issued = savedCaptor.getValue();
                given(
                                repository.findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
                                        "user@example.com", VerificationPurpose.SIGNUP))
                        .willReturn(Optional.of(issued));

                service.confirmCode(
                        "user@example.com", VerificationPurpose.SIGNUP, codeCaptor.getValue());

                assertThat(issued.isVerified()).isTrue();
                assertThat(issued.isUsed()).isFalse();
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("만료된 인증 코드를 입력하면 EMAIL_VERIFICATION_EXPIRED를 던진다")
            void rejectsExpiredCode() {
                EmailVerification expired =
                        EmailVerification.issue(
                                "user@example.com",
                                VerificationPurpose.SIGNUP,
                                "dummy-hash",
                                LocalDateTime.now(clock).minusMinutes(1));
                given(
                                repository.findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
                                        "user@example.com", VerificationPurpose.SIGNUP))
                        .willReturn(Optional.of(expired));

                assertThatThrownBy(() ->
                                service.confirmCode(
                                        "user@example.com", VerificationPurpose.SIGNUP, "123456"))
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(AuthErrorCode.EMAIL_VERIFICATION_EXPIRED);
            }

            @Test
            @DisplayName("인증 코드가 5회 틀리면 EMAIL_VERIFICATION_TOO_MANY_ATTEMPTS를 던진다")
            void blocksAfterFiveWrongAttempts() {
                EmailVerification issued =
                        EmailVerification.issue(
                                "user@example.com",
                                VerificationPurpose.SIGNUP,
                                "not-matching-hash",
                                LocalDateTime.now(clock).plusMinutes(10));
                given(
                                repository.findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
                                        "user@example.com", VerificationPurpose.SIGNUP))
                        .willReturn(Optional.of(issued));

                for (int i = 0; i < 4; i++) {
                    assertThatThrownBy(() ->
                                    service.confirmCode(
                                            "user@example.com",
                                            VerificationPurpose.SIGNUP,
                                            "000000"))
                            .isInstanceOf(BusinessException.class)
                            .extracting("errorCode")
                            .isEqualTo(AuthErrorCode.EMAIL_VERIFICATION_MISMATCH);
                }

                assertThatThrownBy(() ->
                                service.confirmCode(
                                        "user@example.com", VerificationPurpose.SIGNUP, "000000"))
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(AuthErrorCode.EMAIL_VERIFICATION_TOO_MANY_ATTEMPTS);
            }
        }
    }

    @Nested
    class ConsumeVerifiedSignup {

        @Nested
        class Failure {

            @Test
            @DisplayName("인증을 완료하지 않은 이메일로 가입하면 EMAIL_NOT_VERIFIED를 던진다")
            void rejectsUnverifiedEmail() {
                given(
                                repository.findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
                                        any(), eq(VerificationPurpose.SIGNUP)))
                        .willReturn(Optional.empty());

                assertThatThrownBy(() -> service.consumeVerifiedSignup("new@example.com"))
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(AuthErrorCode.EMAIL_NOT_VERIFIED);
            }
        }
    }
}
