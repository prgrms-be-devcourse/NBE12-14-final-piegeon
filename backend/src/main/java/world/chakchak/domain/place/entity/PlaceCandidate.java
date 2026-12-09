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

@Entity
@Table(name = "place_candidate")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlaceCandidate extends BaseEntity {

    // frontend/src/lib/place-deadline.ts(MIN_VOTING_MS, MAX_VOTING_MS, placeVotingDeadline)와 동기화 필요
    static final Duration MIN_VOTING_DURATION = Duration.ofHours(6);
    static final Duration MAX_VOTING_DURATION = Duration.ofDays(7);

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_room_id", nullable = false)
    private Room room;

    @Column(name = "google_place_id", nullable = false)
    private String googlePlaceId;

    @Column(nullable = false)
    private String name;

    @Column(name = "place_type", length = 50)
    private String placeType;

    @Column private String address;

    @Column(name = "google_maps_url", length = 500)
    private String googleMapsUrl;

    // 무중단 배포·롤백 호환을 위해 미사용 컬럼 유지 (신규 저장은 항상 null)
    @Column(name = "photo_name", length = 500)
    private String photoName;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "suggested_by", nullable = false)
    private RoomMember suggestedBy;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "voting_deadline_at")
    private LocalDateTime votingDeadlineAt;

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

    /** frontend/src/lib/place-deadline.ts(placeVotingDeadline)와 계산식을 동기화한다. */
    public static LocalDateTime calculateVotingDeadline(Room room, LocalDateTime now) {
        if (!room.isCoordinated()) {
            return null;
        }
        LocalDateTime departureStart = room.getStartDate().atStartOfDay();
        Duration remaining = Duration.between(now, departureStart);
        if (!remaining.isPositive()) {
            return departureStart;
        }
        Duration clamped = clampVotingDuration(remaining.dividedBy(3));
        LocalDateTime candidate = now.plus(clamped);
        return candidate.isAfter(departureStart) ? departureStart : candidate;
    }

    private static Duration clampVotingDuration(Duration duration) {
        if (duration.compareTo(MIN_VOTING_DURATION) < 0) {
            return MIN_VOTING_DURATION;
        }
        if (duration.compareTo(MAX_VOTING_DURATION) > 0) {
            return MAX_VOTING_DURATION;
        }
        return duration;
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

    /** REVIEWING 중에는 반응·확정이 잠기므로 복귀 시 체류 시간만큼 기한을 보정한다. */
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

    public static long minRespondersFor(long activeMemberCount) {
        return Math.min(2L, Math.max(0L, activeMemberCount));
    }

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
