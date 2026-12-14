package world.chakchak.domain.schedule.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.errorcode.PlaceErrorCode;
import world.chakchak.global.entity.BaseEntity;
import world.chakchak.global.error.BusinessException;

@Entity
@Table(name = "schedule_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScheduleItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "schedule_day_id", nullable = false)
    private ScheduleDay scheduleDay;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "place_candidate_id", nullable = false)
    private PlaceCandidate placeCandidate;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(length = 200)
    private String memo;

    private ScheduleItem(
            ScheduleDay scheduleDay,
            PlaceCandidate placeCandidate,
            int sortOrder,
            LocalTime startTime,
            String memo) {
        this.scheduleDay = scheduleDay;
        this.placeCandidate = placeCandidate;
        this.sortOrder = sortOrder;
        this.startTime = startTime;
        this.memo = memo;
    }

    public static ScheduleItem create(
            ScheduleDay scheduleDay,
            PlaceCandidate placeCandidate,
            int sortOrder,
            LocalTime startTime,
            String memo) {
        if (!placeCandidate.isConfirmed()) {
            throw new BusinessException(PlaceErrorCode.PLACE_NOT_CONFIRMED);
        }
        return new ScheduleItem(scheduleDay, placeCandidate, sortOrder, startTime, memo);
    }

    public void update(LocalTime startTime, String memo) {
        this.startTime = startTime;
        this.memo = memo;
    }

    public void changeSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void moveTo(ScheduleDay scheduleDay, int sortOrder) {
        this.scheduleDay = scheduleDay;
        this.sortOrder = sortOrder;
    }
}
