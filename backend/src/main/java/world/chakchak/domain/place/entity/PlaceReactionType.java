package world.chakchak.domain.place.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 장소 후보에 대한 멤버의 반응. (P-04, P-10)
 *
 * <p>명세 DTO에서는 이 enum을 PlaceReaction이라 부르지만, ERD 엔티티 이름(PlaceReaction)과 겹쳐서 PlaceReactionType으로 한다.
 */
@Getter
@RequiredArgsConstructor
public enum PlaceReactionType {
    WANT("가고 싶어요"),
    NOPE("별로예요"),
    ABSTAIN("미응답");

    /** 화면에 보여줄 이름 */
    private final String label;

    /** 사용자가 직접 선택할 수 있는 반응인지 (ABSTAIN은 스케줄러만 부여한다) */
    public boolean isUserSelectable() {
        return this == WANT || this == NOPE;
    }
}
