package world.chakchak.domain.memo.dto;

import world.chakchak.domain.room.entity.RoomMember;

/** 메모 카테고리를 만든 멤버, 메모를 쓴 멤버. 방을 나간 멤버도 이름이 그대로 보인다. */
public record MemoMemberResponse(Long memberId, String name) {

    public static MemoMemberResponse from(RoomMember member) {
        return new MemoMemberResponse(member.getId(), member.getUser().getName());
    }
}
