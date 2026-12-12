package world.chakchak.domain.place.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 멤버 변동에 따라 달라지므로 DB에 저장하지 않고 조회 시점에 계산한다. */
@Getter
@RequiredArgsConstructor
public enum PlaceStage {
    COMPLEMENT("한 명만 원해요"),
    PARTIAL("몇 명이 좋아해요"),
    FULL("다 같이 가고 싶어요"),
    CONFIRMED("확정");

    private final String label;

    public static PlaceStage of(boolean confirmed, long wantCount, long activeMemberCount) {
        if (confirmed) {
            return CONFIRMED;
        }
        if (activeMemberCount > 0 && wantCount >= activeMemberCount) {
            return FULL;
        }
        if (wantCount >= 2) {
            return PARTIAL;
        }
        return COMPLEMENT;
    }
}
