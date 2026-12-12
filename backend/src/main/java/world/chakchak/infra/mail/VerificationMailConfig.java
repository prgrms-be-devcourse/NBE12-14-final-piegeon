package world.chakchak.infra.mail;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import world.chakchak.domain.auth.service.VerificationMailSender;

@Configuration
public class VerificationMailConfig {

    @Bean
    public VerificationMailSender verificationMailSender(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${spring.mail.host:}") String mailHost,
            @Value("${app.auth.mail-from}") String fromAddress) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailHost != null && !mailHost.isBlank() && mailSender != null) {
            return new SmtpVerificationMailSender(mailSender, fromAddress);
        }
        return new LoggingVerificationMailSender();
    }
}
