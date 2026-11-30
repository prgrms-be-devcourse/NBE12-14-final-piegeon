package world.chakchak.domain.memo.dto;

import java.time.LocalDateTime;
import world.chakchak.domain.memo.entity.MemoItem;

/** 메모 하나. 순서값은 서버가 계산하고 응답에는 내보내지 않는다. 목록 안의 순서가 화면 순서다. */
public record MemoResponse(
        Long memoId,
        Long categoryId,
        String content,
        MemoMemberResponse writtenBy,
        LocalDateTime createdAt,
        LocalDateTime modifiedAt) {

    public static MemoResponse from(MemoItem item) {
        return new MemoResponse(
                item.getId(),
                item.getMemoCategory().getId(),
                item.getContent(),
                MemoMemberResponse.from(item.getMember()),
                item.getCreatedAt(),
                item.getModifiedAt());
    }
}
