package world.chakchak.domain.memo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 메모 추가와 내용 수정의 요청 본문. 앞뒤 공백은 엔티티가 지운다. */
public record MemoRequest(
        @NotBlank(message = "메모 내용은 필수입니다.") @Size(max = 500, message = "메모 내용은 500자 이하여야 합니다.")
                String content) {}
