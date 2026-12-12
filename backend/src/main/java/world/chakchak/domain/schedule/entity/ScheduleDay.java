package world.chakchak.domain.schedule.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.global.entity.BaseEntity;

@Entity
@Table(name = "schedule_day")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScheduleDay extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_id", nullable = false)
    private Room room;

    @Column(name = "day_index", nullable = false)
    private int dayIndex;

    // 방 잠금은 동시 요청을 직렬화할 뿐 낡은 화면의 덮어쓰기(lost update)는 막지 못해 version으로 충돌을 감지한다.
    @Column(nullable = false)
    private long version;

    private ScheduleDay(Room room, int dayIndex) {
        this.room = room;
        this.dayIndex = dayIndex;
        this.version = 0;
    }

    public static ScheduleDay create(Room room, int dayIndex) {
        return new ScheduleDay(room, dayIndex);
    }

    public boolean isSameVersion(long dayVersion) {
        return this.version == dayVersion;
    }

    public void increaseVersion() {
        this.version++;
    }

    public void changeDayIndex(int dayIndex) {
        this.dayIndex = dayIndex;
    }

    public LocalDate getDate() {
        return room.getStartDate().plusDays(dayIndex - 1L);
    }
}
