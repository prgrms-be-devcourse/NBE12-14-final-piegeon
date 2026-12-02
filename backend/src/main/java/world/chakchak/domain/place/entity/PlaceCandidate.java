package world.chakchak.domain.place.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.global.entity.BaseEntity;

/**
 * 방에 올라온 장소 후보 하나. (테이블 place_candidate, V6, V10, V26, V27)
 *
 * <p>후보를 자유롭게 등록하고, 칸반 칸은 WANT 반응(PlaceReaction) 수로 계산한다. 조율 방은 등록 시 동적 투표 기한(voting_deadline_at)이
 * 설정되며, 기한이 지나 미응답 처리(deadline_processed_at)되면 최소 응답자 수(2명, 1인 방은 1명) 이상이 응답하고 실제 응답자(WANT + NOPE)
 * 과반수 초과일 때 확정할 수 있다. confirmed_at이 있으면 확정된 장소다.
 */
@Entity
@Table(name = "place_candidate")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlaceCandidate extends BaseEntity {

    // 프론트엔드 동기화 대상: frontend/src/lib/place-deadline.ts (MIN_VOTING_MS, MAX_VOTING_MS,
    // placeVotingDeadline).
    // 기한 하한·상한이나 계산식을 바꿀 때는 프론트엔드 미리보기/표시 로직도 함께 맞춰야 한다.
    static final Duration MIN_VOTING_DURATION = Duration.ofHours(6);
    static final Duration MAX_VOTING_DURATION = Duration.ofDays(7);

    // 후보가 속한 방
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_room_id", nullable = false)
    private Room room;

    // 같은 방에 같은 장소는 한 번만 올라간다 (DB UNIQUE)
    @Column(name = "google_place_id", nullable = false)
    private String googlePlaceId;

    @Column(nullable = false)
    private String name;

    @Column(name = "place_type", length = 50)
    private String placeType;

    @Column private String address;

    // 장소 상세(P-10)의 "지도에서 보기" 링크. Google이 준 값
    @Column(name = "google_maps_url", length = 500)
    private String googleMapsUrl;

    // 예전 사진 프록시에서 쓰던 컬럼. 지금은 쓰지 않아 새로 저장할 때 null이 들어간다 (무중단 배포를 위해 컬럼만 유지)
    @Column(name = "photo_name", length = 500)
    private String photoName;

    // 후보를 등록한 멤버
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "suggested_by", nullable = false)
    private RoomMember suggestedBy;

    // null이면 미확정
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    // 투표 기한 (조율 방만 설정, 자유 방은 null)
    @Column(name = "voting_deadline_at")
    private LocalDateTime votingDeadlineAt;

    // 기한 만료 미응답 처리 시각 (미처리면 null)
    @Column(name = "deadline_processed_at")
    private LocalDateTime deadlineProcessedAt;

    private PlaceCandidate(
            Room room,
            String googlePlaceId,
            String name,
            String placeType,
            String address,
            String googleMapsUrl,
            String photoName,
            RoomMember suggestedBy,
            LocalDateTime votingDeadlineAt) {
        this.room = room;
        this.googlePlaceId = googlePlaceId;
        this.name = name;
        this.placeType = placeType;
        this.address = address;
        this.googleMapsUrl = googleMapsUrl;
        this.photoName = photoName;
        this.suggestedBy = suggestedBy;
        this.votingDeadlineAt = votingDeadlineAt;
    }

    public static PlaceCandidate create(
            Room room,
            String googlePlaceId,
            String name,
            String placeType,
            String address,
            String googleMapsUrl,
            String photoName,
            RoomMember suggestedBy) {
        return create(
                room,
                googlePlaceId,
                name,
                placeType,
                address,
                googleMapsUrl,
                photoName,
                suggestedBy,
                null);
    }

    public static PlaceCandidate create(
            Room room,
            String googlePlaceId,
            String name,
            String placeType,
            String address,
            String googleMapsUrl,
            String photoName,
            RoomMember suggestedBy,
            LocalDateTime votingDeadlineAt) {
        return new PlaceCandidate(
                room,
                googlePlaceId,
                name,
                placeType,
                address,
                googleMapsUrl,
                photoName,
                suggestedBy,
                votingDeadlineAt);
    }

    /**
     * 조율 방 장소 후보의 동적 투표 마감 시각을 계산한다. 자유 방은 기한이 없어 null을 돌려준다.
     *
     * <p>출발 시각(여행 시작일 00:00)까지 남은 시간의 1/3을 [6시간, 7일] 범위로 고정해 등록 시각에 더하고, 출발 시각을 넘지 않게 자른다. 이미 출발
     * 시각이 됐거나 지났으면 출발 시각 그대로 돌려준다.
     *
     * <p>프론트엔드 동기화 대상: {@code frontend/src/lib/place-deadline.ts} ({@code placeVotingDeadline}).
     * 계산식이나 상수를 변경할 때 반드시 함께 수정한다.
     */
    public static LocalDateTime calculateVotingDeadline(Room room, LocalDateTime now) {
        if (!room.isCoordinated()) {
            return null;
        }
        LocalDateTime departureStart = room.getStartDate().atStartOfDay();
        Duration remaining = Duration.between(now, departureStart);
        if (!remaining.isPositive()) {
            return departureStart;
        }
        Duration oneThird = remaining.dividedBy(3);
        Duration clamped;
        if (oneThird.compareTo(MIN_VOTING_DURATION) < 0) {
            clamped = MIN_VOTING_DURATION;
        } else if (oneThird.compareTo(MAX_VOTING_DURATION) > 0) {
            clamped = MAX_VOTING_DURATION;
        } else {
            clamped = oneThird;
        }
        LocalDateTime candidate = now.plus(clamped);
        return candidate.isAfter(departureStart) ? departureStart : candidate;
    }

    public void confirm(Clock clock) {
        if (isConfirmed()) {
            return;
        }
        this.confirmedAt = LocalDateTime.now(clock);
    }

    public boolean isConfirmed() {
        return confirmedAt != null;
    }

    public void markDeadlineProcessed(LocalDateTime processedAt) {
        if (isDeadlineProcessed()) {
            return;
        }
        this.deadlineProcessedAt = processedAt;
    }

    public boolean isDeadlineProcessed() {
        return deadlineProcessedAt != null;
    }

    /**
     * 최종 확정 투표(REVIEWING)에 머문 시간만큼 미확정·미처리 후보의 투표 기한을 연장한다.
     *
     * <p>REVIEWING 중에는 반응과 확정이 막혀 있으므로, 복귀 시 그 시간만큼 기한을 뒤로 미뤄 후보별 남은 응답 시간을 보존한다. 출발 시각(여행 시작일
     * 00:00)을 넘지 않게 자르며, 이미 확정됐거나 미응답 처리됐거나 기한이 없거나 연장해도 기존 기한보다 늦어지지 않으면 바꾸지 않는다.
     */
    public void extendVotingDeadlineBy(Duration reviewingDuration) {
        if (isConfirmed()
                || isDeadlineProcessed()
                || votingDeadlineAt == null
                || reviewingDuration == null
                || !reviewingDuration.isPositive()) {
            return;
        }
        LocalDateTime departureStart = room.getStartDate().atStartOfDay();
        LocalDateTime extended = votingDeadlineAt.plus(reviewingDuration);
        LocalDateTime capped = extended.isAfter(departureStart) ? departureStart : extended;
        if (capped.isAfter(votingDeadlineAt)) {
            this.votingDeadlineAt = capped;
        }
    }

    /** 미응답 처리 후 확정에 필요한 최소 실제 응답자 수(WANT + NOPE). 2명 이상 방은 2명, 1인 방은 1명이다. */
    public static long minRespondersFor(long activeMemberCount) {
        return Math.min(2L, Math.max(0L, activeMemberCount));
    }

    /**
     * 지금 확정할 수 있는지 판정한다.
     *
     * <p>이미 확정됐거나 활동 멤버가 없으면 false다. 미응답 처리 전이면 활동 멤버 전원 WANT, 처리 후이면 최소 응답자 수(2명, 1인 방은 1명) 이상이
     * 응답했고 실제 응답자(WANT + NOPE)의 과반수 초과(WANT * 2 > respondedCount)일 때만 true다.
     */
    public boolean canConfirm(long wantCount, long nopeCount, long activeMemberCount) {
        if (isConfirmed() || activeMemberCount <= 0) {
            return false;
        }
        if (isDeadlineProcessed()) {
            long minResponders = minRespondersFor(activeMemberCount);
            long respondedCount = wantCount + nopeCount;
            return respondedCount >= minResponders && wantCount * 2 > respondedCount;
        }
        return wantCount >= activeMemberCount;
    }
}
