package world.chakchak.domain.room.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;

public record InvitePreviewResponse(
        Long roomId,
        String name,
        String destination,
        LocalDate startDate,
        LocalDate endDate,
        RoomType type,
        RoomStatus status,
        LocalDateTime surveyClosedAt,
        long memberCount,
        boolean joinable,
        NotJoinableReason notJoinableReason,
        boolean surveyRequired) {

    public static InvitePreviewResponse from(
            Room room, long memberCount, NotJoinableReason notJoinableReason) {
        return new InvitePreviewResponse(
                room.getId(),
                room.getName(),
                room.getDestination(),
                room.getStartDate(),
                room.getEndDate(),
                room.getRoomType(),
                room.getStatus(),
                room.getSurveyClosedAt(),
                memberCount,
                notJoinableReason == null,
                notJoinableReason,
                room.isSurveyRequiredOnJoin());
    }
}
