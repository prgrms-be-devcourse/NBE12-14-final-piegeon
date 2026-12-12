package world.chakchak.infra.mail;

import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import world.chakchak.domain.auth.entity.VerificationPurpose;
import world.chakchak.domain.auth.errorcode.AuthErrorCode;
import world.chakchak.domain.auth.service.VerificationMailSender;
import world.chakchak.global.error.BusinessException;

/** Gmail SMTP 등 실제 메일 설정(spring.mail.host)이 있을 때만 활성화되는 발송 구현체. */
@Slf4j
public class SmtpVerificationMailSender implements VerificationMailSender {

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public SmtpVerificationMailSender(JavaMailSender mailSender, String fromAddress) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Override
    public void sendVerificationCode(String toEmail, VerificationPurpose purpose, String code) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(toEmail);
        message.setSubject(subjectFor(purpose));
        message.setText(bodyFor(purpose, code));
        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.error("인증 메일 발송 실패: purpose={}", purpose, e);
            throw new BusinessException(AuthErrorCode.MAIL_SEND_FAILED);
        }
    }

    private String subjectFor(VerificationPurpose purpose) {
        return switch (purpose) {
            case SIGNUP -> "[착착] 회원가입 이메일 인증 코드";
            case PASSWORD_RESET -> "[착착] 비밀번호 재설정 인증 코드";
        };
    }

    private String bodyFor(VerificationPurpose purpose, String code) {
        String action = purpose == VerificationPurpose.SIGNUP ? "회원가입" : "비밀번호 재설정";
        return """
        안녕하세요, 착착입니다.

        %s을(를) 완료하려면 아래 6자리 인증 코드를 입력해 주세요.

        인증 코드: %s

        이 코드는 10분 동안 유효합니다. 본인이 요청하지 않았다면 이 메일을 무시해 주세요.
        """
                .formatted(action, code);
    }
}
