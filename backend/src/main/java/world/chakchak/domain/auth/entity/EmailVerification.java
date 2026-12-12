package world.chakchak.domain.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.user.entity.User;
import world.chakchak.global.entity.BaseEntity;

@Entity
@Table(name = "email_verifications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerification extends BaseEntity {

    @Column(nullable = false, length = 255)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private VerificationPurpose purpose;

    @Column(name = "code_hash", nullable = false, length = 255)
    private String codeHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    private EmailVerification(
            String email, VerificationPurpose purpose, String codeHash, LocalDateTime expiresAt) {
        this.email = email;
        this.purpose = purpose;
        this.codeHash = codeHash;
        this.expiresAt = expiresAt;
        this.failedAttempts = 0;
    }

    public static EmailVerification issue(
            String email, VerificationPurpose purpose, String codeHash, LocalDateTime expiresAt) {
        return new EmailVerification(User.normalizeEmail(email), purpose, codeHash, expiresAt);
    }

    public boolean isExpired(LocalDateTime now) {
        return now.isAfter(expiresAt);
    }

    public boolean isUsed() {
        return usedAt != null;
    }

    public boolean isVerified() {
        return verifiedAt != null;
    }

    public boolean isAttemptsExhausted(int maxAttempts) {
        return failedAttempts >= maxAttempts;
    }

    public void recordFailedAttempt() {
        this.failedAttempts++;
    }

    public void markVerified(LocalDateTime now) {
        this.verifiedAt = now;
    }

    public void markUsed(LocalDateTime now) {
        if (this.verifiedAt == null) {
            this.verifiedAt = now;
        }
        this.usedAt = now;
    }
}
