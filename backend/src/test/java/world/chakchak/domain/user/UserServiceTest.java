package world.chakchak.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import world.chakchak.domain.user.entity.AuthProvider;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.errorcode.UserErrorCode;
import world.chakchak.domain.user.repository.UserRepository;
import world.chakchak.domain.user.service.UserService;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock private UserRepository userRepository;

    @InjectMocks private UserService userService;

    @Test
    @DisplayName("같은 이메일의 가입이 동시에 들어와 DB unique 제약에 걸리면 EMAIL_ALREADY_EXISTS를 던진다")
    void registerConcurrentDuplicate() {
        given(userRepository.findByEmail("tester@example.com")).willReturn(Optional.empty());
        given(userRepository.saveAndFlush(any(User.class)))
                .willThrow(
                        new DataIntegrityViolationException(
                                "Duplicate entry for key 'uk_users_email'"));

        assertThatThrownBy(
                        () -> userService.register("tester@example.com", "테스터", "hashed-password"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(UserErrorCode.EMAIL_ALREADY_EXISTS);
    }

    @Test
    @DisplayName("OAuth로 가입된 이메일로 일반 가입을 시도하면 EMAIL_ALREADY_REGISTERED_OAUTH를 던진다")
    void registerBlocksOAuthEmail() {
        User oauthUser =
                User.createOAuth("oauth@example.com", "소셜유저", AuthProvider.GOOGLE, "google-sub-1");
        given(userRepository.findByEmail("oauth@example.com")).willReturn(Optional.of(oauthUser));

        assertThatThrownBy(
                        () -> userService.register("oauth@example.com", "테스터", "hashed-password"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(UserErrorCode.EMAIL_ALREADY_REGISTERED_OAUTH);
    }

    @Test
    @DisplayName("일반 가입된 이메일로 OAuth 가입을 시도하면 EMAIL_ALREADY_REGISTERED_LOCAL을 던진다")
    void oauthBlocksLocalEmail() {
        User localUser = User.create("local@example.com", "일반유저", "hashed");
        given(userRepository.findByAuthProviderAndProviderId(AuthProvider.GOOGLE, "google-sub-2"))
                .willReturn(Optional.empty());
        given(userRepository.findByEmail("local@example.com")).willReturn(Optional.of(localUser));

        assertThatThrownBy(() ->
                        userService.findOrRegisterOAuth(
                                AuthProvider.GOOGLE, "google-sub-2", "local@example.com", "일반유저"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(UserErrorCode.EMAIL_ALREADY_REGISTERED_LOCAL);
    }

    @Test
    @DisplayName("아이디 찾기 응답의 이메일 마스킹은 앞부분만 남기고 가린다")
    void masksEmailByLocalPartLength() {
        User oauthUser = User.createOAuth("dongjun@gmail.com", "동준", AuthProvider.GOOGLE, "sub-1");
        User shortUser = User.create("ab@naver.com", "동준", "hash");
        given(userRepository.findAllByNameOrderByCreatedAtDesc("동준"))
                .willReturn(java.util.List.of(oauthUser, shortUser));

        var results = userService.findMaskedAccountsByName("동준");

        assertThat(results)
                .extracting("maskedEmail")
                .containsExactly("do***@gmail.com", "a*@naver.com");
    }

    @Test
    @DisplayName("세션은 남아 있지만 사용자가 없으면 내 정보 조회는 UNAUTHORIZED를 던진다")
    void getMeWithoutUser() {
        given(userRepository.findById(1L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getMe(1L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(CommonErrorCode.UNAUTHORIZED);
    }
}
