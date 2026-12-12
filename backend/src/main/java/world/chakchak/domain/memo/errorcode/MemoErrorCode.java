package world.chakchak.domain.memo.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum MemoErrorCode implements ErrorCode {
    MEMO_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "메모 카테고리를 찾을 수 없어요."),
    MEMO_NOT_FOUND(HttpStatus.NOT_FOUND, "메모를 찾을 수 없어요."),
    MEMO_CATEGORY_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "카테고리는 여행방마다 10개까지 만들 수 있어요."),
    MEMO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "메모는 카테고리마다 50개까지 남길 수 있어요."),
    MEMO_VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 사람이 먼저 이 메모를 고쳤어요. 새 내용을 보고 다시 저장해 주세요.");

    private final HttpStatus status;
    private final String message;
}
