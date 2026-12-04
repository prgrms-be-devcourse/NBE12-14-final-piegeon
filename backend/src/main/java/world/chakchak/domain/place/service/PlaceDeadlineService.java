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

/**
 * 장소 후보 투표 기한 만료 처리. 기한이 지난 미확정 후보의 미응답 활동 멤버에게 ABSTAIN 반응을 부여한다.
 *
 * <p>방마다 별도 트랜잭션과 방 잠금으로 처리해, 사용자가 동시에 반응하거나 확정하는 요청과 한 줄로 선다.
 */
@Service
@RequiredArgsConstructor
public class PlaceDeadlineService {

    private final RoomService roomService;
    private final RoomMemberService roomMemberService;
    private final PlaceCandidateRepository placeCandidateRepository;
    private final PlaceReactionRepository placeReactionRepository;
    private final ChangeLogService changeLogService;
    private final Clock clock;

    /** 기한 지난 미확정·미처리 후보가 있는 조율 PLANNING 방 id 목록. 읽기 전용이다. */
    @Transactional(readOnly = true)
    public List<Long> findRoomIdsWithDueCandidates() {
        return placeCandidateRepository.findRoomIdsWithDueVotingDeadlines(
                RoomType.COORDINATED, RoomStatus.PLANNING, LocalDateTime.now(clock));
    }

    /**
     * 방 하나의 기한 지난 장소 후보들을 미응답 처리한다.
     *
     * <p>반드시 방 잠금(FOR UPDATE)을 첫 쿼리로 잡고, 잠금 이후 시각으로 대상 후보를 다시 읽는다. 자동 확정은 하지 않는다.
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
            Set<Long> reactedMemberIds =
                    reactedMemberIdsByPlace.getOrDefault(candidate.getId(), Set.of());
            for (RoomMember member : activeMembers) {
                if (!reactedMemberIds.contains(member.getId())) {
                    placeReactionRepository.save(
                            PlaceReaction.create(candidate, member, PlaceReactionType.ABSTAIN));
                }
            }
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

    /**
     * 최종 확정 투표(REVIEWING)에서 일정 조율(PLANNING)로 돌아온 조율 방의 미확정·미처리 장소 후보 기한을 REVIEWING에 머문 시간만큼 연장한다.
     *
     * <p>호출자가 방 잠금({@code RoomService.getForUpdate})을 잡은 트랜잭션 안에서 방 상태를 PLANNING으로 되돌린 뒤 같은 트랜잭션으로
     * 부른다.
     */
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
