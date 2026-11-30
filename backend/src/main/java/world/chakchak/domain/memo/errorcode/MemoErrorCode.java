package world.chakchak.domain.memo.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

/** 메모 보드(메모 카테고리, 메모) 관련 에러 코드. 상수 이름이 곧 응답의 code다. */
@Getter
@RequiredArgsConstructor
public enum MemoErrorCode implements ErrorCode {
    // 없거나 다른 방의 메모 카테고리
    MEMO_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "메모 카테고리를 찾을 수 없습니다."),
    // 없거나 다른 방의 메모
    MEMO_NOT_FOUND(HttpStatus.NOT_FOUND, "메모를 찾을 수 없습니다."),
    // 방마다 메모 카테고리 10개를 넘음
    MEMO_CATEGORY_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "메모 카테고리는 방마다 10개까지 만들 수 있습니다."),
    // 메모 카테고리마다 메모 50개를 넘음
    MEMO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "메모는 메모 카테고리마다 50개까지 남길 수 있습니다.");

    private final HttpStatus status;
    private final String message;
}
