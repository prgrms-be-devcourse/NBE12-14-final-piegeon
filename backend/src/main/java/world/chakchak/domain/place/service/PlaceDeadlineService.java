package world.chakchak.domain.place.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.service.ChangeLogService;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.entity.PlaceReaction;
import world.chakchak.domain.place.entity.PlaceReactionType;
import world.chakchak.domain.place.repository.PlaceCandidateRepository;
import world.chakchak.domain.place.repository.PlaceReactionRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;

@Service
@RequiredArgsConstructor
public class PlaceDeadlineService {

    private final RoomService roomService;
    private final RoomMemberService roomMemberService;
    private final PlaceCandidateRepository placeCandidateRepository;
    private final PlaceReactionRepository placeReactionRepository;
    private final ChangeLogService changeLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<Long> findRoomIdsWithDueCandidates() {
        return placeCandidateRepository.findRoomIdsWithDueVotingDeadlines(
                RoomType.COORDINATED, RoomStatus.PLANNING, LocalDateTime.now(clock));
    }

    /**
     * 방별 트랜잭션에서 방 락을 첫 쿼리로 잡아 사용자 반응·확정 요청과 직렬화한다.
     *
     * <p>기획상 기한 만료 시 미응답(ABSTAIN)만 기록하고 자동 확정은 하지 않는다.
     */
    @Transactional
    public void processRoomDeadlines(Long roomId) {
        Room room = roomService.getForUpdate(roomId);
        if (!room.isCoordinated() || room.getStatus() != RoomStatus.PLANNING) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<PlaceCandidate> dueCandidates =
                placeCandidateRepository.findDueVotingDeadlinesByRoomId(roomId, now);
        if (dueCandidates.isEmpty()) {
            return;
        }

        List<RoomMember> activeMembers = roomMemberService.getActiveMembers(roomId);
        Map<Long, Set<Long>> reactedMemberIdsByPlace =
                placeReactionRepository.findAllByPlaceCandidateIn(dueCandidates).stream()
                        .collect(
                                Collectors.groupingBy(
                                        reaction -> reaction.getPlaceCandidate().getId(),
                                        Collectors.mapping(
                                                reaction -> reaction.getMember().getId(),
                                                Collectors.toSet())));

        for (PlaceCandidate candidate : dueCandidates) {
            markMissingReactionsAsAbstain(
                    candidate,
                    activeMembers,
                    reactedMemberIdsByPlace.getOrDefault(candidate.getId(), Set.of()));
            candidate.markDeadlineProcessed(now);
            changeLogService.record(
                    room,
                    null,
                    EntityType.PLACE_CANDIDATE,
                    candidate.getId(),
                    EventKind.PLACE_DEADLINE_PROCESSED,
                    ActionStatus.UPDATE,
                    candidate.getName() + ": 응답 기한이 지나 미응답 처리됐어요");
        }
    }

    private void markMissingReactionsAsAbstain(
            PlaceCandidate candidate, List<RoomMember> activeMembers, Set<Long> reactedMemberIds) {
        for (RoomMember member : activeMembers) {
            if (!reactedMemberIds.contains(member.getId())) {
                placeReactionRepository.save(
                        PlaceReaction.create(candidate, member, PlaceReactionType.ABSTAIN));
            }
        }
    }

    /** 호출자가 방 잠금을 잡은 트랜잭션 안에서 REVIEWING 체류 시간만큼 미처리 후보 기한을 연장한다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void extendDeadlinesForReviewing(
            Room lockedRoom, LocalDateTime reviewingStartedAt, LocalDateTime now) {
        if (!lockedRoom.isCoordinated() || reviewingStartedAt == null || now == null) {
            return;
        }
        Duration reviewingDuration = Duration.between(reviewingStartedAt, now);
        if (!reviewingDuration.isPositive()) {
            return;
        }
        List<PlaceCandidate> candidates =
                placeCandidateRepository.findUnprocessedWithVotingDeadlineByRoomId(
                        lockedRoom.getId());
        for (PlaceCandidate candidate : candidates) {
            candidate.extendVotingDeadlineBy(reviewingDuration);
        }
    }
}
