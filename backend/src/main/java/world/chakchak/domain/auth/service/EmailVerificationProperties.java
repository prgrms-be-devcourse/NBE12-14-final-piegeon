package world.chakchak.domain.auth.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.auth.email-verification")
public record EmailVerificationProperties(
        boolean required, Duration codeTtl, Duration verifiedTtl, int maxAttempts) {}
