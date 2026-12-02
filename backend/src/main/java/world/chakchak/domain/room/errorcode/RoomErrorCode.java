package world.chakchak.domain.room.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum RoomErrorCode implements ErrorCode {
    ROOM_NOT_FOUND(HttpStatus.NOT_FOUND, "방을 찾을 수 없습니다."),
    ROOM_EXPIRED(HttpStatus.GONE, "만료된 방에는 합류할 수 없습니다."),
    INVITE_CODE_NOT_FOUND(HttpStatus.NOT_FOUND, "초대 코드를 찾을 수 없습니다."),
    ALREADY_MEMBER(HttpStatus.CONFLICT, "이미 활동 중인 방 멤버입니다."),
    REJOIN_NOT_ALLOWED(HttpStatus.CONFLICT, "탈퇴한 방에는 다시 합류할 수 없습니다."),
    ROOM_CAPACITY_EXCEEDED(HttpStatus.CONFLICT, "방 정원(최대 10명)이 초과되어 입장할 수 없습니다."),
    DEPARTURE_TOO_SOON(HttpStatus.BAD_REQUEST, "출발일은 현재 시각으로부터 24시간을 초과해 선택해 주세요."),
    DEPARTURE_TOO_FAR(HttpStatus.BAD_REQUEST, "출발일은 1년 이내로 선택해 주세요."),
    INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "여행 기간을 확인해 주세요."),
    // 조율 방 전용 기능(설문 제출, 자유 안건, 최종 확정)이나 조율 방이 아닌 방 전용 기능(메모 보드)을 다른 방 종류에서 요청 (ADR 0002)
    ROOM_TYPE_NOT_SUPPORTED(HttpStatus.CONFLICT, "이 방 종류에서는 할 수 없는 요청입니다.");

    private final HttpStatus status;
    private final String message;
}
