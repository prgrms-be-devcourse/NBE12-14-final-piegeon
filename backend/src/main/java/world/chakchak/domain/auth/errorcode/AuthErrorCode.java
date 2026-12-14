package world.chakchak.domain.auth.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

/** 인증 도메인의 에러 코드. 로그인 안 됨(UNAUTHORIZED)과 권한 없음(FORBIDDEN)은 모든 API에 공통이라 CommonErrorCode에 있다. */
@Getter
@RequiredArgsConstructor
public enum AuthErrorCode implements ErrorCode {
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 맞지 않아요."),
    OAUTH_LOGIN_REQUIRED(HttpStatus.BAD_REQUEST, "소셜 로그인으로 가입된 계정이에요. 소셜 로그인을 이용해 주세요."),
    EMAIL_VERIFICATION_NOT_FOUND(HttpStatus.BAD_REQUEST, "먼저 이메일 인증 코드를 요청해 주세요."),
    EMAIL_VERIFICATION_EXPIRED(HttpStatus.BAD_REQUEST, "인증 코드가 만료되었어요. 다시 요청해 주세요."),
    EMAIL_VERIFICATION_MISMATCH(HttpStatus.BAD_REQUEST, "인증 코드가 맞지 않아요."),
    EMAIL_VERIFICATION_TOO_MANY_ATTEMPTS(
            HttpStatus.TOO_MANY_REQUESTS, "인증 시도 횟수를 초과했어요. 새 코드를 요청해 주세요."),
    EMAIL_VERIFICATION_ALREADY_USED(HttpStatus.BAD_REQUEST, "이미 사용된 인증 코드예요. 다시 요청해 주세요."),
    EMAIL_NOT_VERIFIED(HttpStatus.BAD_REQUEST, "이메일 인증을 완료한 뒤 가입할 수 있어요."),
    MAIL_SEND_FAILED(HttpStatus.BAD_GATEWAY, "인증 메일을 보내지 못했어요. 잠시 후 다시 시도해 주세요."),
    OAUTH_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "현재 소셜 로그인을 사용할 수 없어요."),
    OAUTH_INVALID_STATE(HttpStatus.BAD_REQUEST, "소셜 로그인 요청이 만료되었거나 올바르지 않아요. 다시 시도해 주세요."),
    OAUTH_PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "소셜 로그인 인증에 실패했어요. 잠시 후 다시 시도해 주세요."),
    OAUTH_EMAIL_NOT_VERIFIED(HttpStatus.BAD_REQUEST, "이메일 인증이 완료된 소셜 계정만 이용할 수 있어요.");

    private final HttpStatus status;
    private final String message;
}
