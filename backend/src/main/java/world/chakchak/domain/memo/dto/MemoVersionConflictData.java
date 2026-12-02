package world.chakchak.domain.memo.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** MEMO_VERSION_CONFLICT 응답의 data. 프론트는 이걸 보고 보드를 다시 불러와 새 내용을 보여 준다. */
public record MemoVersionConflictData(
        @Schema(description = "충돌한 메모 ID", example = "12") Long memoId,
        @Schema(description = "지금 메모의 버전. 다시 저장할 때 이 값을 보낸다", example = "3") long currentVersion) {}
