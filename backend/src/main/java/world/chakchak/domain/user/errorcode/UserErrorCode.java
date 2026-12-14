package world.chakchak.domain.user.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum UserErrorCode implements ErrorCode {
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 가입된 이메일이에요."),
    EMAIL_ALREADY_REGISTERED_OAUTH(HttpStatus.CONFLICT, "이미 소셜 로그인으로 가입된 이메일이에요. 소셜 로그인을 이용해 주세요."),
    EMAIL_ALREADY_REGISTERED_LOCAL(HttpStatus.CONFLICT, "이미 이메일로 가입된 계정이에요. 이메일 로그인을 이용해 주세요."),
    OAUTH_PASSWORD_CHANGE_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "소셜 로그인으로 가입한 계정은 비밀번호를 변경할 수 없어요."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없어요.");

    private final HttpStatus status;
    private final String message;
}
