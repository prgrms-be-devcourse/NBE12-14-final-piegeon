package world.chakchak.domain.room.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;

public record RoomSummaryResponse(
        Long roomId,
        String name,
        String destination,
        LocalDate startDate,
        LocalDate endDate,
        RoomType type,
        RoomStatus status,
        long memberCount,
        LocalDateTime opinionDeadlineAt,
        boolean mySurveySubmitted) {

    public RoomSummaryResponse(
            Long roomId,
            String name,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            RoomType type,
            RoomStatus status,
            Long memberCount,
            Long surveyResponseCount,
            LocalDateTime opinionDeadlineAt) {
        this(
                roomId,
                name,
                destination,
                startDate,
                endDate,
                type,
                status,
                memberCount,
                opinionDeadlineAt,
                surveyResponseCount > 0);
    }
}
