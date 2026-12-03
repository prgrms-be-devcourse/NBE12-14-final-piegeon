package world.chakchak.domain.memo.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import world.chakchak.domain.memo.entity.MemoItem;

/** 메모 하나. 순서값은 서버가 계산하고 응답에는 내보내지 않는다. 목록 안의 순서가 화면 순서다. version은 고칠 때 그대로 돌려보낸다. */
public record MemoResponse(
        Long memoId,
        Long categoryId,
        String content,
        MemoMemberResponse writtenBy,
        LocalDateTime createdAt,
        LocalDateTime modifiedAt,
        @Schema(description = "메모의 버전. 처음 0이고 내용이 바뀔 때마다 1씩 오른다. 고칠 때 그대로 보낸다", example = "0")
                long version) {

    public static MemoResponse from(MemoItem item) {
        return new MemoResponse(
                item.getId(),
                item.getMemoCategory().getId(),
                item.getContent(),
                MemoMemberResponse.from(item.getMember()),
                item.getCreatedAt(),
                item.getModifiedAt(),
                item.getVersion());
    }
}
