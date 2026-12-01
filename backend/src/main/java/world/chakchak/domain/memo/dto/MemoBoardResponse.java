package world.chakchak.domain.memo.dto;

import java.util.List;

/** 메모 보드. 메모 카테고리를 순서대로 담고, 각 메모 카테고리에 그 안의 메모를 순서대로 담는다. */
public record MemoBoardResponse(List<MemoCategoryResponse> categories) {

    public MemoBoardResponse {
        categories = List.copyOf(categories);
    }
}
