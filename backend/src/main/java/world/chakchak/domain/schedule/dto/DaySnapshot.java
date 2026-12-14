package world.chakchak.domain.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.schedule.entity.ScheduleDay;
import world.chakchak.domain.schedule.entity.ScheduleItem;

public record DaySnapshot(
        Long scheduleDayId, long dayIndex, LocalDate date, long version, List<ItemResponse> items) {

    public record ItemResponse(
            Long itemId,
            Long placeId,
            String name,
            String address,
            @JsonFormat(pattern = "HH:mm") LocalTime startTime,
            String memo) {}

    public static DaySnapshot of(ScheduleDay day, List<ScheduleItem> items) {
        return new DaySnapshot(
                day.getId(),
                day.getDayIndex(),
                day.getDate(),
                day.getVersion(),
                items.stream().map(DaySnapshot::toItem).toList());
    }

    private static ItemResponse toItem(ScheduleItem item) {
        PlaceCandidate place = item.getPlaceCandidate();
        return new ItemResponse(
                item.getId(),
                place.getId(),
                place.getName(),
                place.getAddress(),
                item.getStartTime(),
                item.getMemo());
    }
}
