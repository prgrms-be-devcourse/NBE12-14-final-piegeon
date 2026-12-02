package world.chakchak.domain.place.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

/**
 * 장소 후보(PlaceCandidate)와 반응(PlaceReaction) 관련 에러 코드.
 *
 * <p>상수 이름이 곧 응답의 code다. 노션 명세(API 명세서와 Mock Server)의 P-01~P-09 에러 표에 적힌 이름을 그대로 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum PlaceErrorCode implements ErrorCode {
    // 없거나 다른 방의 장소 후보 (P-04~P-09, B-02)
    PLACE_CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND, "장소 후보를 찾을 수 없어요."),
    // Google에 없는 장소 (P-02)
    PLACE_NOT_FOUND(HttpStatus.NOT_FOUND, "장소 정보를 찾을 수 없어요. 다시 검색해 주세요."),
    // 같은 방에 이미 올라온 장소 (P-02)
    PLACE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "이 여행방에 이미 올라온 장소예요."),
    // 후보 수가 (여행 일수 × 10)개를 넘음 (P-02)
    PLACE_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "장소 후보는 여행 하루당 10곳까지 올릴 수 있어요."),
    // 이미 확정된 장소에 동의·취소·삭제 (P-04, P-05, P-07)
    PLACE_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "이미 확정된 장소예요."),
    // 활동 멤버 전원이 동의하지 않았는데 확정하기 (P-06)
    NOT_FULLY_AGREED(HttpStatus.CONFLICT, "모두 가고 싶어요를 눌러야 확정할 수 있어요."),
    // 투표 기한이 지난 후보에서 최소 응답자 수(2명, 1인 방은 1명) 미만인데 확정하기 (P-06)
    INSUFFICIENT_RESPONDERS(HttpStatus.CONFLICT, "응답한 사람이 부족해서 아직 확정할 수 없어요."),
    // 투표 기한이 지난 후보에서 응답자 과반수가 가고 싶어요를 누르지 않았는데 확정하기 (P-06)
    MAJORITY_NOT_REACHED(HttpStatus.CONFLICT, "응답자 과반수가 가고 싶어해야 확정할 수 있어요."),
    // 사용자가 직접 선택할 수 없는 반응(ABSTAIN 등)을 보냄 (P-04)
    INVALID_PLACE_REACTION(HttpStatus.BAD_REQUEST, "가고 싶어요 또는 별로예요만 고를 수 있어요."),
    // 등록자가 아닌데 후보 삭제 (P-07)
    NOT_PLACE_OWNER(HttpStatus.FORBIDDEN, "장소를 올린 사람만 지울 수 있어요."),
    // 일정 블록이 가리키는 장소를 삭제 (P-07, 조율 방이 아닌 방). 일정에서 먼저 빼야 한다
    PLACE_IN_SCHEDULE(HttpStatus.CONFLICT, "일정에 들어 있는 장소는 지울 수 없어요. 일정에서 먼저 빼 주세요."),
    // 확정 안 된 장소를 일정 블록에 배치 (B-02, 장소 규칙이라 여기에 둠)
    PLACE_NOT_CONFIRMED(HttpStatus.CONFLICT, "확정된 장소만 일정에 넣을 수 있어요."),
    // Google Places 호출 실패 (P-01, P-02)
    PLACES_API_ERROR(HttpStatus.BAD_GATEWAY, "장소 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String message;
}
