package world.chakchak.domain.place.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum PlaceErrorCode implements ErrorCode {
    PLACE_CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND, "장소 후보를 찾을 수 없어요."),
    PLACE_NOT_FOUND(HttpStatus.NOT_FOUND, "장소 정보를 찾을 수 없어요. 다시 검색해 주세요."),
    PLACE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "이 여행방에 이미 올라온 장소예요."),
    PLACE_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "장소 후보는 여행 하루당 10곳까지 올릴 수 있어요."),
    PLACE_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "이미 확정된 장소예요."),
    NOT_FULLY_AGREED(HttpStatus.CONFLICT, "모두 가고 싶어요를 눌러야 확정할 수 있어요."),
    INSUFFICIENT_RESPONDERS(HttpStatus.CONFLICT, "응답한 사람이 부족해서 아직 확정할 수 없어요."),
    MAJORITY_NOT_REACHED(HttpStatus.CONFLICT, "응답자 과반수가 가고 싶어해야 확정할 수 있어요."),
    INVALID_PLACE_REACTION(HttpStatus.BAD_REQUEST, "가고 싶어요 또는 별로예요만 고를 수 있어요."),
    NOT_PLACE_OWNER(HttpStatus.FORBIDDEN, "장소를 올린 사람만 지울 수 있어요."),
    PLACE_IN_SCHEDULE(HttpStatus.CONFLICT, "일정에 들어 있는 장소는 지울 수 없어요. 일정에서 먼저 빼 주세요."),
    PLACE_NOT_CONFIRMED(HttpStatus.CONFLICT, "확정된 장소만 일정에 넣을 수 있어요."),
    PLACES_API_ERROR(HttpStatus.BAD_GATEWAY, "장소 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요."),
    PLACES_QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "장소 검색 요청 한도에 도달했어요. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String message;
}
