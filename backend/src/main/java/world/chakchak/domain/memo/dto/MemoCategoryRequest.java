package world.chakchak.domain.memo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 메모 카테고리 추가와 이름 수정의 요청 본문. 앞뒤 공백은 엔티티가 지운다. */
public record MemoCategoryRequest(
        @NotBlank(message = "메모 카테고리 이름은 필수입니다.")
                @Size(max = 30, message = "메모 카테고리 이름은 30자 이하여야 합니다.")
                String name) {}
