package world.chakchak.infra.mail;

import lombok.extern.slf4j.Slf4j;
import world.chakchak.domain.auth.entity.VerificationPurpose;
import world.chakchak.domain.auth.service.VerificationMailSender;

/** SMTP 설정이 없는 로컬·테스트 환경에서 인증 코드를 로그로 출력하는 대체 발송기. */
@Slf4j
public class LoggingVerificationMailSender implements VerificationMailSender {

    @Override
    public void sendVerificationCode(String toEmail, VerificationPurpose purpose, String code) {
        log.info("[개발용 인증 메일] to={} purpose={} code={}", toEmail, purpose, code);
    }
}
