package world.chakchak.global.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode {
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력한 내용을 다시 확인해 주세요."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요해요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "볼 수 있는 권한이 없어요."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 주소를 찾을 수 없어요."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식이에요."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식이에요."),
    // 방 단계에서 허용되지 않는 쓰기 요청 (명세 2-1)
    INVALID_STATUS(HttpStatus.CONFLICT, "지금 단계에서는 할 수 없어요."),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 사람이 먼저 고쳤어요. 최신 내용을 다시 불러와 주세요."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많아요. 잠시 후 다시 시도해 주세요."),
    TOO_MANY_STREAMS(HttpStatus.TOO_MANY_REQUESTS, "동시에 열어 둔 화면이 너무 많아요. 다른 탭을 닫아 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버에 문제가 생겼어요. 잠시 후 다시 시도해 주세요."),
    EXTERNAL_API_ERROR(HttpStatus.BAD_GATEWAY, "다른 서비스에서 정보를 받아 오지 못했어요. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String message;
}
