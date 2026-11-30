package world.chakchak.domain.room.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import world.chakchak.domain.room.entity.RoomType;

public record CreateRoomRequest(
        @NotBlank(message = "여행방 이름은 필수입니다.") @Size(max = 50, message = "여행방 이름은 50자 이하여야 합니다.")
                String name,
        @NotBlank(message = "여행지는 필수입니다.") @Size(max = 50, message = "여행지는 50자 이하여야 합니다.")
                String destination,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        // 선택 값. 보내지 않으면 조율 방이다. 방 종류를 모르는 기존 화면도 그대로 방을 만들 수 있다
        RoomType type) {

    public CreateRoomRequest {
        name = trim(name);
        destination = trim(destination);
        type = type == null ? RoomType.COORDINATED : type;
    }

    private static String trim(String value) {
        return value == null ? null : value.strip();
    }
}
