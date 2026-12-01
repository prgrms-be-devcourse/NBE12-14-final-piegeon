package world.chakchak.domain.room.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;

public record RoomDetailResponse(
        Long roomId,
        String name,
        String destination,
        LocalDate startDate,
        LocalDate endDate,
        String inviteCode,
        RoomType type,
        RoomStatus status,
        boolean readOnly,
        LocalDateTime opinionDeadlineAt,
        LocalDateTime surveyClosedAt,
        LocalDateTime finalizedAt,
        // 요청한 사람의 방 멤버 ID. 화면이 members에서 나를 이름으로 찾으면 같은 이름이 둘일 때 나를 못 찾는다
        Long myMemberId,
        List<MemberItem> members) {

    public RoomDetailResponse {
        members = List.copyOf(members);
    }

    public static RoomDetailResponse from(Room room, Long myMemberId, List<MemberItem> members) {
        return new RoomDetailResponse(
                room.getId(),
                room.getName(),
                room.getDestination(),
                room.getStartDate(),
                room.getEndDate(),
                room.getInviteCode(),
                room.getRoomType(),
                room.getStatus(),
                room.getStatus() == RoomStatus.FINALIZED,
                room.getOpinionDeadlineAt(),
                room.getSurveyClosedAt(),
                room.getFinalizedAt(),
                myMemberId,
                members);
    }

    public record MemberItem(
            Long memberId, String name, LocalDateTime joinedAt, boolean surveySubmitted) {}
}
