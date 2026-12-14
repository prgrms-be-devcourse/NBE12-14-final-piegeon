package world.chakchak.domain.user.service;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.user.dto.MaskedAccountResponse;
import world.chakchak.domain.user.dto.UserCredentials;
import world.chakchak.domain.user.dto.UserResponse;
import world.chakchak.domain.user.entity.AuthProvider;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.errorcode.UserErrorCode;
import world.chakchak.domain.user.repository.UserRepository;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;

    /** passwordHash는 이미 해시된 값이어야 한다. */
    @Transactional
    public UserResponse register(String email, String name, String passwordHash) {
        String normalized = User.normalizeEmail(email);
        Optional<User> existing = userRepository.findByEmail(normalized);
        if (existing.isPresent()) {
            throw duplicateEmailExceptionForLocalSignup(existing.get());
        }
        try {
            User user = userRepository.saveAndFlush(User.create(normalized, name, passwordHash));
            return UserResponse.from(user);
        } catch (DataIntegrityViolationException e) {
            // 같은 이메일의 가입 요청이 동시에 들어와 위의 확인을 둘 다 통과한 경우. DB의 uk_users_email에 걸린다.
            Optional<User> raced = userRepository.findByEmail(normalized);
            if (raced.isPresent()) {
                throw duplicateEmailExceptionForLocalSignup(raced.get());
            }
            throw new BusinessException(UserErrorCode.EMAIL_ALREADY_EXISTS);
        }
    }

    /**
     * 소셜 로그인 계정을 찾거나 신규 가입한다.
     *
     * <p>기존 일반 가입자나 다른 소셜 프로바이더가 이미 같은 이메일을 쓰고 있으면 자동 병합하지 않고 거절한다.
     */
    @Transactional
    public UserResponse findOrRegisterOAuth(
            AuthProvider provider, String providerId, String email, String name) {
        Optional<User> byProvider =
                userRepository.findByAuthProviderAndProviderId(provider, providerId.strip());
        if (byProvider.isPresent()) {
            return UserResponse.from(byProvider.get());
        }

        String normalizedEmail = User.normalizeEmail(email);
        Optional<User> byEmail = userRepository.findByEmail(normalizedEmail);
        if (byEmail.isPresent()) {
            throw duplicateEmailExceptionForOAuthSignup(byEmail.get());
        }

        try {
            User created =
                    userRepository.saveAndFlush(
                            User.createOAuth(normalizedEmail, name, provider, providerId));
            return UserResponse.from(created);
        } catch (DataIntegrityViolationException e) {
            Optional<User> racedProvider =
                    userRepository.findByAuthProviderAndProviderId(provider, providerId.strip());
            if (racedProvider.isPresent()) {
                return UserResponse.from(racedProvider.get());
            }
            Optional<User> racedEmail = userRepository.findByEmail(normalizedEmail);
            if (racedEmail.isPresent()) {
                throw duplicateEmailExceptionForOAuthSignup(racedEmail.get());
            }
            throw new BusinessException(UserErrorCode.EMAIL_ALREADY_EXISTS);
        }
    }

    /** 일반 회원가입 인증 코드 발송 전 이메일 중복 여부를 먼저 확인한다. */
    public void assertEmailAvailableForSignup(String email) {
        userRepository
                .findByEmail(User.normalizeEmail(email))
                .ifPresent(user -> {
                    throw duplicateEmailExceptionForLocalSignup(user);
                });
    }

    /** 비밀번호 재설정 대상 일반 계정이 존재하는지 확인한다. 소셜 계정은 거절한다. */
    public void assertLocalAccountExistsForPasswordReset(String email) {
        User user =
                userRepository
                        .findByEmail(User.normalizeEmail(email))
                        .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
        if (user.isOAuthUser()) {
            throw new BusinessException(UserErrorCode.OAUTH_PASSWORD_CHANGE_NOT_ALLOWED);
        }
    }

    @Transactional
    public Long changePasswordByEmail(String email, String encodedPassword) {
        User user =
                userRepository
                        .findByEmail(User.normalizeEmail(email))
                        .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
        user.changePassword(encodedPassword);
        return user.getId();
    }

    /** 이름으로 가입된 계정의 마스킹된 이메일과 가입 방식을 조회한다. */
    public List<MaskedAccountResponse> findMaskedAccountsByName(String name) {
        return userRepository.findAllByNameOrderByCreatedAtDesc(name.strip()).stream()
                .map(user ->
                        new MaskedAccountResponse(
                                maskEmail(user.getEmail()), user.getAuthProvider()))
                .toList();
    }

    /** 로그인한 본인 조회. 세션은 남아 있는데 사용자가 없으면(탈퇴 등) 다시 로그인하게 401로 응답한다. */
    public UserResponse getMe(Long userId) {
        return userRepository
                .findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
    }

    public UserResponse getById(Long userId) {
        return userRepository
                .findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }

    public User getEntityById(Long userId) {
        return userRepository
                .findById(userId)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }

    public Optional<UserCredentials> findCredentialsByEmail(String email) {
        return userRepository.findByEmail(User.normalizeEmail(email)).map(UserCredentials::from);
    }

    static String maskEmail(String email) {
        int atIndex = email.indexOf('@');
        if (atIndex <= 0) {
            return "***";
        }
        String local = email.substring(0, atIndex);
        String domain = email.substring(atIndex);
        if (local.length() == 1) {
            return "*" + domain;
        }
        if (local.length() == 2) {
            return local.charAt(0) + "*" + domain;
        }
        return local.substring(0, 2) + "***" + domain;
    }

    private BusinessException duplicateEmailExceptionForLocalSignup(User existing) {
        if (existing.isOAuthUser()) {
            return new BusinessException(UserErrorCode.EMAIL_ALREADY_REGISTERED_OAUTH);
        }
        return new BusinessException(UserErrorCode.EMAIL_ALREADY_EXISTS);
    }

    private BusinessException duplicateEmailExceptionForOAuthSignup(User existing) {
        if (existing.isOAuthUser()) {
            return new BusinessException(UserErrorCode.EMAIL_ALREADY_REGISTERED_OAUTH);
        }
        return new BusinessException(UserErrorCode.EMAIL_ALREADY_REGISTERED_LOCAL);
    }
}
