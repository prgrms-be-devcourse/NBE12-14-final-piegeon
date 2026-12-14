package world.chakchak.domain.schedule.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public record MoveItemRequest(
        Long afterItemId, @NotNull Long dayVersion, Long targetDayId, Long targetDayVersion) {

    // JSON 직렬화 대상이 아닌 Bean Validation 전용 메서드
    @JsonIgnore
    @AssertTrue(message = "targetDayId를 보내면 targetDayVersion도 보내야 합니다.")
    public boolean isTargetDayVersionPresent() {
        return targetDayId == null || targetDayVersion != null;
    }
}
