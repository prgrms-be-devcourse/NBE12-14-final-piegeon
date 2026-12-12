package world.chakchak.domain.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Locale;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.user.errorcode.UserErrorCode;
import world.chakchak.global.entity.BaseEntity;
import world.chakchak.global.error.BusinessException;

@Entity
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseEntity {

    @Column(nullable = false, length = 255)
    private String email;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_provider", nullable = false, length = 20)
    private AuthProvider authProvider;

    @Column(name = "provider_id", length = 255)
    private String providerId;

    private User(
            String email,
            String name,
            String passwordHash,
            AuthProvider authProvider,
            String providerId) {
        this.email = email;
        this.name = name;
        this.passwordHash = passwordHash;
        this.authProvider = authProvider;
        this.providerId = providerId;
    }

    /** passwordHash는 이미 해시된 값이어야 한다. 평문 비밀번호를 넘기지 않는다. */
    public static User create(String email, String name, String passwordHash) {
        return new User(
                normalizeEmail(email), name.strip(), passwordHash, AuthProvider.LOCAL, null);
    }

    /** 소셜 로그인 사용자 생성. 비밀번호 없이 provider와 providerId로 식별한다. */
    public static User createOAuth(
            String email, String name, AuthProvider authProvider, String providerId) {
        if (authProvider == null || authProvider == AuthProvider.LOCAL) {
            throw new IllegalArgumentException("OAuth 가입에는 소셜 프로바이더가 필요합니다.");
        }
        String trimmedName = normalizeName(name, email);
        return new User(normalizeEmail(email), trimmedName, null, authProvider, providerId.strip());
    }

    public boolean isOAuthUser() {
        return authProvider != AuthProvider.LOCAL;
    }

    public void changePassword(String encodedPassword) {
        if (isOAuthUser()) {
            throw new BusinessException(UserErrorCode.OAUTH_PASSWORD_CHANGE_NOT_ALLOWED);
        }
        this.passwordHash = encodedPassword;
    }

    /** 이메일은 앞뒤 공백을 지우고 소문자로 바꿔서 저장하고 조회한다. */
    public static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String normalizeName(String name, String email) {
        String candidate = (name == null || name.isBlank()) ? email.split("@", 2)[0] : name.strip();
        return candidate.length() > 50 ? candidate.substring(0, 50) : candidate;
    }
}
