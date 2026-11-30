package world.chakchak.domain.memo.dto;

import java.time.LocalDateTime;
import java.util.List;
import world.chakchak.domain.memo.entity.MemoCategory;

/** 메모 카테고리 하나와 그 안의 메모. 메모는 순서대로다. */
public record MemoCategoryResponse(
        Long categoryId,
        String name,
        MemoMemberResponse createdBy,
        LocalDateTime createdAt,
        LocalDateTime modifiedAt,
        List<MemoResponse> memos) {

    public MemoCategoryResponse {
        memos = List.copyOf(memos);
    }

    public static MemoCategoryResponse of(MemoCategory category, List<MemoResponse> memos) {
        return new MemoCategoryResponse(
                category.getId(),
                category.getName(),
                MemoMemberResponse.from(category.getMember()),
                category.getCreatedAt(),
                category.getModifiedAt(),
                memos);
    }
}
