package world.chakchak.domain.room.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.global.entity.BaseEntity;

@Entity
@Table(name = "plan_room")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Room extends BaseEntity {

    public static final int DEFAULT_MAX_CAPACITY = 10;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, length = 50)
    private String destination;

    @Column(name = "max_capacity", nullable = false)
    private int maxCapacity = DEFAULT_MAX_CAPACITY;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "invite_code", nullable = false, unique = true, length = 8)
    private String inviteCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "room_type", nullable = false, length = 20)
    private RoomType roomType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RoomStatus status;

    @Column(name = "opinion_deadline_at")
    private LocalDateTime opinionDeadlineAt;

    @Column(name = "survey_closed_at")
    private LocalDateTime surveyClosedAt;

    @Column(name = "finalized_at")
    private LocalDateTime finalizedAt;

    private Room(
            String name,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            String inviteCode,
            RoomType roomType,
            RoomStatus status,
            LocalDateTime opinionDeadlineAt) {
        this.name = name;
        this.destination = destination;
        this.startDate = startDate;
        this.endDate = endDate;
        this.inviteCode = inviteCode;
        this.roomType = roomType;
        this.status = status;
        this.opinionDeadlineAt = opinionDeadlineAt;
    }

    /**
     * 조율 방을 원하는 상태로 만든다. 의견 기한은 생성 시각 + 3일과 출발일 0시 중 이른 시각이다.
     *
     * <p>방 만들기 API는 {@link #create(String, String, LocalDate, LocalDate, String, RoomType, Clock)}를
     * 쓴다. 이 메서드는 상태를 직접 정해야 하는 테스트가 쓴다.
     */
    public static Room create(
            String name,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            String inviteCode,
            RoomStatus status,
            Clock clock) {
        return new Room(
                name,
                destination,
                startDate,
                endDate,
                inviteCode,
                RoomType.COORDINATED,
                status,
                opinionDeadlineAt(startDate, clock));
    }

    /**
     * 방 종류에 맞는 처음 상태와 의견 기한으로 방을 만든다. (ADR 0002)
     *
     * <p>조율 방은 설문부터 시작해서 SURVEYING이고 의견 기한은 생성 시각 + 3일과 출발일 0시 중 이른 시각이다. 조율 방이 아닌 방은 설문이 없어 바로
     * PLANNING이고 의견 기한이 없다(null). 의견 기한이 없으면 설문 마감 대상과 "설문 응답 없는 방" 정리 대상에서 빠진다.
     */
    public static Room create(
            String name,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            String inviteCode,
            RoomType roomType,
            Clock clock) {
        // null이면 아래 분기에서 조율 방이 아닌 방으로 잘못 만들어진다. 요청 DTO가 기본값을 채우지만 팩토리도 스스로 막는다
        Objects.requireNonNull(roomType, "roomType");
        if (roomType == RoomType.COORDINATED) {
            return create(
                    name, destination, startDate, endDate, inviteCode, RoomStatus.SURVEYING, clock);
        }
        return new Room(
                name,
                destination,
                startDate,
                endDate,
                inviteCode,
                roomType,
                RoomStatus.PLANNING,
                null);
    }

    private static LocalDateTime opinionDeadlineAt(LocalDate startDate, Clock clock) {
        LocalDateTime now = LocalDateTime.now(clock);
        return now.plusDays(3).isBefore(startDate.atStartOfDay())
                ? now.plusDays(3)
                : startDate.atStartOfDay();
    }

    /** 설문·안건 투표·장소 전원 동의·최종 확정 투표를 거치는 조율 방인지. 방 종류에 따른 규칙은 모두 이것으로 갈린다. */
    public boolean isCoordinated() {
        return roomType == RoomType.COORDINATED;
    }

    /** 합류한 멤버에게 설문을 요구하는지. 조율 방이면서 최종 확정 전일 때만 요구한다. (합류 응답, 초대 미리보기) */
    public boolean isSurveyRequiredOnJoin() {
        return isCoordinated() && status != RoomStatus.FINALIZED;
    }

    /** 설문 항목(예산·숙소·이동 강도)이 모두 결정돼 계획 단계로 넘어간다. (5-2) */
    public void startPlanning() {
        requireStatus(RoomStatus.SURVEYING);
        this.status = RoomStatus.PLANNING;
    }

    /**
     * 설문 마감 조건을 확인하고, 만족하면 설문을 마감한다. (5-1)
     *
     * <p>활동 멤버 전원이 냈거나, 의견 마감 시각이 지났고 제출이 1건 이상이면 마감한다. 의견 마감 시각이 지났는데 제출이 0건이면 마감하지 않고 방을 EXPIRED로
     * 만든다.
     *
     * @return 이번에 설문을 마감했으면 true. 마감 조건이 아니거나 방이 만료됐으면 false
     */
    public boolean closeSurveyIfReady(
            long activeMemberCount, long responseCount, LocalDateTime now) {
        if (status != RoomStatus.SURVEYING || surveyClosedAt != null) {
            return false;
        }
        // 의견 기한은 조율 방에만 있다. 기한이 없는 방이 이 상태로 들어와도 NPE 대신 "마감 아님"으로 본다
        boolean deadlinePassed = opinionDeadlineAt != null && !now.isBefore(opinionDeadlineAt);
        if (deadlinePassed && responseCount == 0) {
            this.status = RoomStatus.EXPIRED;
            return false;
        }
        if (!deadlinePassed && (activeMemberCount == 0 || responseCount < activeMemberCount)) {
            return false;
        }
        if (responseCount == 0) {
            this.status = RoomStatus.EXPIRED;
            return false;
        }
        this.surveyClosedAt = now;
        return true;
    }

    /** 최종 확정 투표를 열어 보드·장소 편집을 잠근다. (C-01) */
    public void startReview() {
        requireStatus(RoomStatus.PLANNING);
        this.status = RoomStatus.REVIEWING;
    }

    /** 최종 확정 투표가 동의로 결정됐다. 이후 모든 수정이 막힌다. (7-1, 10-1) */
    public void finalizePlan(LocalDateTime now) {
        requireStatus(RoomStatus.REVIEWING);
        this.status = RoomStatus.FINALIZED;
        this.finalizedAt = now;
    }

    /** 최종 확정 투표가 반대로 끝났거나 미결 마감돼 계획 단계로 돌아간다. (7-1, 10-1) */
    public void returnToPlanning() {
        requireStatus(RoomStatus.REVIEWING);
        this.status = RoomStatus.PLANNING;
    }

    /**
     * 출발일 00:00(D-DAY)까지 조율 방을 확정하지 못해 만료된다. 이후 읽기 전용이다. (13-3)
     *
     * <p>설문 조율을 끝내지 못한 SURVEYING 방과, 계획 단계에 머문 PLANNING 방이 대상이다. D-DAY부터는 최종 확정 투표를 열 수 없어 PLANNING
     * 방을 그대로 두면 영영 확정할 수 없다. 자유 방은 확정 단계가 없어 만료되지 않는다.
     */
    public void expire() {
        if (!isCoordinated() || (status != RoomStatus.SURVEYING && status != RoomStatus.PLANNING)) {
            throw new IllegalStateException(
                    "만료할 수 없는 방입니다: roomId="
                            + getId()
                            + ", roomType="
                            + roomType
                            + ", status="
                            + status);
        }
        this.status = RoomStatus.EXPIRED;
    }

    // 상태 전이는 방 잠금 안에서 상태를 확인한 뒤에만 부르므로, 여기서 어긋나면 코드 버그다
    private void requireStatus(RoomStatus expected) {
        if (status != expected) {
            throw new IllegalStateException(
                    "방 상태가 " + expected + "가 아니라 " + status + "입니다: roomId=" + getId());
        }
    }
}
