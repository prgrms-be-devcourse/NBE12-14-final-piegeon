package world.chakchak.domain.memo.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 메모 내용 수정의 요청 본문. 앞뒤 공백은 엔티티가 지운다. */
public record UpdateMemoRequest(
        @Schema(description = "새 내용. 앞뒤 공백을 지운 뒤 1~500자", example = "여권과 충전기")
                @NotBlank(message = "메모 내용은 필수입니다.")
                @Size(max = 500, message = "메모 내용은 500자 이하여야 합니다.")
                String content,
        @Schema(
                        description =
                                "고치기 시작할 때 보드에서 받은 이 메모의 version 그대로. 지금 버전과 다르면 409 MEMO_VERSION_CONFLICT",
                        example = "0")
                @NotNull(message = "메모 버전은 필수입니다.")
                Long version) {}
