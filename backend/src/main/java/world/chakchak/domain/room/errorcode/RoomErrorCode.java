package world.chakchak.domain.room.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum RoomErrorCode implements ErrorCode {
    ROOM_NOT_FOUND(HttpStatus.NOT_FOUND, "여행방을 찾을 수 없어요."),
    ROOM_EXPIRED(HttpStatus.GONE, "이미 닫힌 여행방이라 들어갈 수 없어요."),
    INVITE_CODE_NOT_FOUND(HttpStatus.NOT_FOUND, "초대 코드를 찾을 수 없어요. 코드가 맞는지 다시 확인해 주세요."),
    ALREADY_MEMBER(HttpStatus.CONFLICT, "이미 들어와 있는 여행방이에요."),
    REJOIN_NOT_ALLOWED(HttpStatus.CONFLICT, "나간 여행방에는 다시 들어갈 수 없어요."),
    ROOM_CAPACITY_EXCEEDED(HttpStatus.CONFLICT, "여행방 정원(최대 10명)이 다 차서 들어갈 수 없어요."),
    DEPARTURE_TOO_SOON(HttpStatus.BAD_REQUEST, "출발까지 24시간 넘게 남은 날로 출발일을 골라 주세요."),
    DEPARTURE_TOO_FAR(HttpStatus.BAD_REQUEST, "출발일은 1년 안으로 골라 주세요."),
    INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "여행 기간은 1일부터 31일까지예요. 오는 날을 다시 골라 주세요."),
    // 조율 방 전용 기능(설문 제출, 자유 안건, 최종 확정)이나 조율 방이 아닌 방 전용 기능(메모 보드)을 다른 방 종류에서 요청 (ADR 0002)
    ROOM_TYPE_NOT_SUPPORTED(HttpStatus.CONFLICT, "이 방 종류에서는 쓸 수 없는 기능이에요.");

    private final HttpStatus status;
    private final String message;
}
