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
    MEMO_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "메모 카테고리를 찾을 수 없어요."),
    // 없거나 다른 방의 메모
    MEMO_NOT_FOUND(HttpStatus.NOT_FOUND, "메모를 찾을 수 없어요."),
    // 방마다 메모 카테고리 10개를 넘음
    MEMO_CATEGORY_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "카테고리는 여행방마다 10개까지 만들 수 있어요."),
    // 메모 카테고리마다 메모 50개를 넘음
    MEMO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "메모는 카테고리마다 50개까지 남길 수 있어요."),
    // 고치기 시작한 뒤 다른 멤버가 먼저 이 메모를 고침. data에 지금 버전을 담는다
    MEMO_VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 사람이 먼저 이 메모를 고쳤어요. 새 내용을 보고 다시 저장해 주세요.");

    private final HttpStatus status;
    private final String message;
}
