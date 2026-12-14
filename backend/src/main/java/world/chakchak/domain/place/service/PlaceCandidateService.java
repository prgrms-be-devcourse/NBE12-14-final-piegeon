package world.chakchak.domain.place.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.changelog.service.ChangeLogService;
import world.chakchak.domain.comment.dto.CommentListResponse;
import world.chakchak.domain.comment.dto.CommentRequest;
import world.chakchak.domain.comment.dto.CommentResponse;
import world.chakchak.domain.comment.service.CommentService;
import world.chakchak.domain.place.dto.GooglePlace;
import world.chakchak.domain.place.dto.MajorityNotReachedData;
import world.chakchak.domain.place.dto.MemberRef;
import world.chakchak.domain.place.dto.NotFullyAgreedData;
import world.chakchak.domain.place.dto.PlaceAlreadyRegisteredData;
import world.chakchak.domain.place.dto.PlaceBoardResponse;
import world.chakchak.domain.place.dto.PlaceCandidateItem;
import world.chakchak.domain.place.dto.PlaceCategory;
import world.chakchak.domain.place.dto.PlaceConfirmResponse;
import world.chakchak.domain.place.dto.PlaceDetailResponse;
import world.chakchak.domain.place.dto.PlaceLimitExceededData;
import world.chakchak.domain.place.dto.PlaceStage;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.entity.PlaceReaction;
import world.chakchak.domain.place.entity.PlaceReactionType;
import world.chakchak.domain.place.errorcode.PlaceErrorCode;
import world.chakchak.domain.place.event.PlaceAgreementChangedEvent;
import world.chakchak.domain.place.repository.PlaceCandidateRepository;
import world.chakchak.domain.place.repository.PlaceReactionRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;
import world.chakchak.domain.schedule.service.ScheduleDayService;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

@Service
@RequiredArgsConstructor
public class PlaceCandidateService {

    static final String PLACE_AGREEMENT_CHANGED = "place.agreement_changed";
    private static final int CANDIDATES_PER_DAY = 10;

    private static final Comparator<PlaceCandidateItem> BOARD_ORDER =
            Comparator.comparing(PlaceCandidateItem::stage, Comparator.reverseOrder())
                    .thenComparing(PlaceCandidateItem::agreeCount, Comparator.reverseOrder())
                    .thenComparing(PlaceCandidateItem::placeId);

    private final RoomService roomService;
    private final PlatformTransactionManager transactionManager;
    private final PlaceSearchClient placeSearchClient;
    private final RoomMemberService roomMemberService;
    private final PlaceCandidateRepository placeCandidateRepository;
    private final PlaceReactionRepository placeReactionRepository;
    private final CommentService commentService;
    private final ChangeLogService changeLogService;
    private final ScheduleDayService scheduleDayService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteReactionsByMember(Long memberId) {
        placeReactionRepository.deleteAllByMemberId(memberId);
    }

    /**
     * 외부 Google 호출 대기 중 DB 커넥션·방 락 점유를 피하기 위해 @Transactional 대신 TransactionTemplate으로 [비잠금 선검증 ->
     * 외부 호출 -> 방 락 재검증·저장] 세 단계로 나눈다.
     */
    public PlaceCandidateItem register(Long roomId, Long userId, String googlePlaceId) {
        precheckBeforeGoogleCall(roomId, userId, googlePlaceId);

        GooglePlace place =
                placeSearchClient
                        .findById(googlePlaceId)
                        .orElseThrow(() -> new BusinessException(PlaceErrorCode.PLACE_NOT_FOUND));

        return new TransactionTemplate(transactionManager)
                .execute(status -> registerInTransaction(roomId, userId, place));
    }

    private void precheckBeforeGoogleCall(Long roomId, Long userId, String googlePlaceId) {
        // 유료 Google 호출 전에 비멤버·상태 오류·한도 초과·중복을 먼저 걸러낸다. 비잠금 조회라 저장 시점에 재검증한다.
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(status -> {
            RoomMember member = roomMemberService.getActiveMember(roomId, userId);
            Room room = member.getRoom();
            requirePlanning(room);
            requireCandidateSlotAvailable(room, googlePlaceId);
        });
    }

    private void requirePlanning(Room room) {
        if (room.getStatus() != RoomStatus.PLANNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }
    }

    private void requireCandidateSlotAvailable(Room room, String googlePlaceId) {
        long limit = candidateLimitOf(room);
        if (placeCandidateRepository.countByRoom(room) >= limit) {
            throw new BusinessException(
                    PlaceErrorCode.PLACE_LIMIT_EXCEEDED, new PlaceLimitExceededData(limit));
        }

        Optional<PlaceCandidate> existing =
                placeCandidateRepository.findByRoomAndGooglePlaceId(room, googlePlaceId);
        if (existing.isPresent()) {
            throw new BusinessException(
                    PlaceErrorCode.PLACE_ALREADY_REGISTERED,
                    new PlaceAlreadyRegisteredData(existing.get().getId()));
        }
    }

    private PlaceCandidateItem registerInTransaction(Long roomId, Long userId, GooglePlace place) {
        // 첫 쿼리로 방 잠금: 방을 먼저 읽으면 JPA 1차 캐시 때문에 잠금 이후에도 낡은 상태로 판단하게 된다.
        Room room = roomService.getForUpdate(roomId);
        RoomMember member = roomMemberService.getActiveMember(roomId, userId);
        requirePlanning(room);
        requireCandidateSlotAvailable(room, place.googlePlaceId());

        LocalDateTime votingDeadlineAt =
                PlaceCandidate.calculateVotingDeadline(room, LocalDateTime.now(clock));
        PlaceCandidate candidate =
                placeCandidateRepository.save(
                        PlaceCandidate.create(
                                room,
                                place.googlePlaceId(),
                                place.name(),
                                place.placeType(),
                                place.address(),
                                place.googleMapsUrl(),
                                // Place Photos 과금 방지 + 무중단 롤백 호환을 위해 photo_name은 null 저장
                                null,
                                member,
                                votingDeadlineAt));
        placeReactionRepository.save(
                PlaceReaction.create(candidate, member, PlaceReactionType.WANT));
        if (!room.isCoordinated()) {
            candidate.confirm(clock);
        }

        changeLogService.record(
                room,
                member,
                EntityType.PLACE_CANDIDATE,
                candidate.getId(),
                EventKind.PLACE_REGISTERED,
                ActionStatus.CREATE,
                candidate.getName() + (room.isCoordinated() ? ": 후보로 올라왔어요" : ": 가고 싶은 곳에 추가됐어요"));

        long activeMemberCount = roomMemberService.countActiveMembers(roomId);
        // user는 지연 로딩(open-in-view: false)이라 트랜잭션 안에서 읽어야 한다.
        MemberRef me = new MemberRef(member.getId(), member.getUser().getName());
        return new PlaceCandidateItem(
                candidate.getId(),
                candidate.getGooglePlaceId(),
                candidate.getName(),
                candidate.getAddress(),
                candidate.getPlaceType(),
                PlaceDetailResponse.CategoryLabel.of(
                        PlaceCategory.fromGoogleType(candidate.getPlaceType())),
                PlaceStage.of(candidate.isConfirmed(), 1, activeMemberCount),
                1,
                List.of(me),
                0,
                List.of(),
                me,
                candidate.getConfirmedAt(),
                0,
                candidate.getVotingDeadlineAt(),
                candidate.getDeadlineProcessedAt(),
                candidate.canConfirm(1, 0, activeMemberCount),
                0);
    }

    @Transactional(readOnly = true)
    public PlaceBoardResponse getBoard(Long roomId, Long userId) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        Room room = me.getRoom();
        long activeMemberCount = roomMemberService.countActiveMembers(roomId);

        Map<Long, List<MemberRef>> agreedByPlace = membersByPlace(room, PlaceReactionType.WANT);
        Map<Long, List<MemberRef>> nopedByPlace = membersByPlace(room, PlaceReactionType.NOPE);
        Map<Long, Long> abstainCountByPlace = abstainCountsByPlace(room);
        Map<Long, Long> commentCountByPlace = commentService.countOnPlacesInRoom(roomId);

        List<PlaceCandidateItem> candidates =
                placeCandidateRepository.findAllByRoom(room).stream()
                        .map(candidate ->
                                toItem(
                                        candidate,
                                        agreedByPlace.getOrDefault(candidate.getId(), List.of()),
                                        nopedByPlace.getOrDefault(candidate.getId(), List.of()),
                                        abstainCountByPlace.getOrDefault(candidate.getId(), 0L),
                                        commentCountByPlace.getOrDefault(candidate.getId(), 0L),
                                        activeMemberCount))
                        .sorted(BOARD_ORDER)
                        .toList();

        return new PlaceBoardResponse(activeMemberCount, candidateLimitOf(room), candidates);
    }

    @Transactional(readOnly = true)
    public PlaceDetailResponse getDetail(Long roomId, Long placeId, Long userId) {
        roomMemberService.getActiveMember(roomId, userId);
        return toDetail(roomId, getCandidateInRoom(roomId, placeId));
    }

    @Transactional
    public PlaceDetailResponse react(
            Long roomId, Long placeId, Long userId, PlaceReactionType reaction) {
        if (reaction == null || !reaction.isUserSelectable()) {
            throw new BusinessException(PlaceErrorCode.INVALID_PLACE_REACTION);
        }
        // 첫 쿼리로 방 잠금: 동시 반응 시 칸 계산과 이력 기록을 직렬화한다.
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        PlaceCandidate candidate = getReactableCandidate(room, placeId);
        Optional<PlaceReaction> mine =
                placeReactionRepository.findByPlaceCandidateAndMember(candidate, me);
        if (mine.isPresent() && mine.get().getReaction() == reaction) {
            return toDetail(roomId, candidate);
        }
        PlaceStage before = currentStage(candidate, roomId);

        mine.ifPresentOrElse(
                existing -> existing.change(reaction),
                () -> placeReactionRepository.save(PlaceReaction.create(candidate, me, reaction)));

        return detailAfterChange(room, me, candidate, before);
    }

    @Transactional
    public PlaceDetailResponse cancelReaction(Long roomId, Long placeId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        PlaceCandidate candidate = getReactableCandidate(room, placeId);
        Optional<PlaceReaction> mine =
                placeReactionRepository.findByPlaceCandidateAndMember(candidate, me);
        if (mine.isEmpty()) {
            return toDetail(roomId, candidate);
        }
        PlaceStage before = currentStage(candidate, roomId);

        placeReactionRepository.delete(mine.get());

        return detailAfterChange(room, me, candidate, before);
    }

    @Transactional
    public PlaceConfirmResponse confirm(Long roomId, Long placeId, Long userId) {
        // 첫 쿼리로 방 잠금: 확정 직전 멤버 이탈·반응 취소와의 경합을 막는다.
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        requirePlanning(room);
        PlaceCandidate candidate = getCandidateInRoom(roomId, placeId);

        // 멱등 처리: 이미 확정됐으면 그대로 성공을 돌려줘 동시 확정 요청에도 이력이 한 번만 남는다.
        if (candidate.isConfirmed()) {
            return new PlaceConfirmResponse(candidate.getId(), candidate.getConfirmedAt());
        }

        validateConfirmable(candidate, roomId);

        candidate.confirm(clock);
        changeLogService.record(
                room,
                me,
                EntityType.PLACE_CANDIDATE,
                candidate.getId(),
                EventKind.PLACE_CONFIRMED,
                ActionStatus.CONFIRM,
                candidate.getName() + ": 확정됐어요");
        return new PlaceConfirmResponse(candidate.getId(), candidate.getConfirmedAt());
    }

    private void validateConfirmable(PlaceCandidate candidate, Long roomId) {
        long activeMemberCount = roomMemberService.countActiveMembers(roomId);
        long wantCount =
                placeReactionRepository.countByPlaceCandidateAndReactionAndMember_LeftAtIsNull(
                        candidate, PlaceReactionType.WANT);
        if (candidate.isDeadlineProcessed()) {
            long nopeCount =
                    placeReactionRepository.countByPlaceCandidateAndReactionAndMember_LeftAtIsNull(
                            candidate, PlaceReactionType.NOPE);
            long respondedCount = wantCount + nopeCount;
            long minResponders = PlaceCandidate.minRespondersFor(activeMemberCount);
            if (!candidate.canConfirm(wantCount, nopeCount, activeMemberCount)) {
                PlaceErrorCode errorCode =
                        respondedCount < minResponders
                                ? PlaceErrorCode.INSUFFICIENT_RESPONDERS
                                : PlaceErrorCode.MAJORITY_NOT_REACHED;
                throw new BusinessException(
                        errorCode,
                        new MajorityNotReachedData(wantCount, respondedCount, minResponders));
            }
            return;
        }
        if (!candidate.canConfirm(wantCount, 0, activeMemberCount)) {
            throw new BusinessException(
                    PlaceErrorCode.NOT_FULLY_AGREED,
                    new NotFullyAgreedData(wantCount, activeMemberCount));
        }
    }

    @Transactional
    public void delete(Long roomId, Long placeId, Long userId) {
        // 첫 쿼리로 방 잠금: 삭제 중 동시 반응·확정 요청과 직렬화한다.
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        PlaceCandidate candidate = getDeletableCandidate(room, placeId);
        // 코멘트 작성은 방 락을 잡지 않으므로 후보 행을 별도로 잠가 동시 코멘트 저장과 직렬화한다.
        placeCandidateRepository.findByIdForUpdate(candidate.getId());

        placeReactionRepository.deleteAllByPlaceCandidate(candidate);
        commentService.deleteOnPlace(candidate.getId());
        placeCandidateRepository.delete(candidate);

        changeLogService.record(
                room,
                me,
                EntityType.PLACE_CANDIDATE,
                candidate.getId(),
                EventKind.PLACE_DELETED,
                ActionStatus.DELETE,
                candidate.getName() + ": 삭제됐어요");
    }

    @Transactional(readOnly = true)
    public CommentListResponse getComments(Long roomId, Long placeId, Long userId) {
        roomMemberService.getActiveMember(roomId, userId);
        getCandidateInRoom(roomId, placeId);
        return new CommentListResponse(commentService.getOnPlace(placeId));
    }

    @Transactional
    public CommentResponse addComment(
            Long roomId, Long placeId, Long userId, CommentRequest request) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        requireCommentableStatus(me.getRoom().getStatus());
        PlaceCandidate candidate = getCandidateInRoom(roomId, placeId);
        try {
            return CommentResponse.from(commentService.addOnPlace(candidate, me, request.body()));
        } catch (DataIntegrityViolationException e) {
            // 방 락 없이 저장하므로 동시 삭제로 인한 FK 위반은 후보 없음으로 변환한다.
            throw new BusinessException(PlaceErrorCode.PLACE_CANDIDATE_NOT_FOUND);
        }
    }

    private void requireCommentableStatus(RoomStatus status) {
        if (status != RoomStatus.SURVEYING
                && status != RoomStatus.PLANNING
                && status != RoomStatus.REVIEWING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }
    }

    private PlaceDetailResponse toDetail(Long roomId, PlaceCandidate candidate) {
        Map<Long, PlaceReactionType> reactionByMember =
                placeReactionRepository.findAllByPlaceCandidate(candidate).stream()
                        .collect(
                                Collectors.toMap(
                                        reaction -> reaction.getMember().getId(),
                                        PlaceReaction::getReaction));

        List<PlaceDetailResponse.MemberReaction> reactions =
                roomMemberService.getActiveMemberSummaries(roomId).stream()
                        .map(member -> {
                            PlaceReactionType type = reactionByMember.get(member.getMemberId());
                            return new PlaceDetailResponse.MemberReaction(
                                    member.getMemberId(),
                                    member.getName(),
                                    type == null
                                            ? null
                                            : PlaceDetailResponse.ReactionLabel.of(type));
                        })
                        .toList();

        long agreeCount = countReactions(reactions, PlaceReactionType.WANT);
        long nopeCount = countReactions(reactions, PlaceReactionType.NOPE);
        long abstainCount = countReactions(reactions, PlaceReactionType.ABSTAIN);
        long activeMemberCount = reactions.size();

        return new PlaceDetailResponse(
                candidate.getId(),
                candidate.getGooglePlaceId(),
                candidate.getName(),
                PlaceDetailResponse.CategoryLabel.of(
                        PlaceCategory.fromGoogleType(candidate.getPlaceType())),
                candidate.getAddress(),
                candidate.getGoogleMapsUrl(),
                PlaceStage.of(candidate.isConfirmed(), agreeCount, activeMemberCount),
                agreeCount,
                activeMemberCount,
                toMemberRef(candidate.getSuggestedBy()),
                candidate.getCreatedAt(),
                candidate.getConfirmedAt(),
                reactions,
                commentService.countOnPlace(candidate.getId()),
                abstainCount,
                candidate.getVotingDeadlineAt(),
                candidate.getDeadlineProcessedAt(),
                candidate.canConfirm(agreeCount, nopeCount, activeMemberCount));
    }

    private long countReactions(
            List<PlaceDetailResponse.MemberReaction> reactions, PlaceReactionType type) {
        return reactions.stream()
                .filter(reaction ->
                        reaction.reaction() != null && reaction.reaction().value() == type)
                .count();
    }

    private PlaceCandidate getReactableCandidate(Room room, Long placeId) {
        requirePlanning(room);
        PlaceCandidate candidate = getCandidateInRoom(room.getId(), placeId);
        if (candidate.isConfirmed()) {
            throw new BusinessException(PlaceErrorCode.PLACE_ALREADY_CONFIRMED);
        }
        return candidate;
    }

    private PlaceCandidate getDeletableCandidate(Room room, Long placeId) {
        if (room.isCoordinated()) {
            return getReactableCandidate(room, placeId);
        }
        requirePlanning(room);
        PlaceCandidate candidate = getCandidateInRoom(room.getId(), placeId);
        if (scheduleDayService.isPlaceInSchedule(candidate.getId())) {
            throw new BusinessException(PlaceErrorCode.PLACE_IN_SCHEDULE);
        }
        return candidate;
    }

    private PlaceStage currentStage(PlaceCandidate candidate, Long roomId) {
        long wantCount =
                placeReactionRepository.countByPlaceCandidateAndReactionAndMember_LeftAtIsNull(
                        candidate, PlaceReactionType.WANT);
        return PlaceStage.of(
                candidate.isConfirmed(), wantCount, roomMemberService.countActiveMembers(roomId));
    }

    private PlaceDetailResponse detailAfterChange(
            Room room, RoomMember me, PlaceCandidate candidate, PlaceStage before) {
        PlaceDetailResponse detail = toDetail(room.getId(), candidate);
        if (detail.stage() != before) {
            changeLogService.record(
                    room,
                    me,
                    EntityType.PLACE_CANDIDATE,
                    candidate.getId(),
                    EventKind.PLACE_STAGE_CHANGED,
                    ActionStatus.UPDATE,
                    candidate.getName()
                            + ": "
                            + before.getLabel()
                            + " → "
                            + detail.stage().getLabel());
        }
        // 칸이 같아도 동의 수가 바뀔 수 있어 보드 갱신용 SSE는 항상 발행한다.
        eventPublisher.publishEvent(
                new RoomEvent(
                        room.getId(),
                        null,
                        PLACE_AGREEMENT_CHANGED,
                        new PlaceAgreementChangedEvent(
                                candidate.getId(), detail.stage(), detail.agreeCount())));
        return detail;
    }

    public PlaceCandidate getCandidateInRoom(Long roomId, Long placeId) {
        return placeCandidateRepository
                .findByIdAndRoom_Id(placeId, roomId)
                .orElseThrow(() -> new BusinessException(PlaceErrorCode.PLACE_CANDIDATE_NOT_FOUND));
    }

    private Map<Long, List<MemberRef>> membersByPlace(Room room, PlaceReactionType type) {
        return placeReactionRepository
                .findAllByPlaceCandidate_RoomAndReactionAndMember_LeftAtIsNull(room, type)
                .stream()
                .collect(
                        Collectors.groupingBy(
                                reaction -> reaction.getPlaceCandidate().getId(),
                                Collectors.mapping(
                                        reaction -> toMemberRef(reaction.getMember()),
                                        Collectors.toList())));
    }

    private Map<Long, Long> abstainCountsByPlace(Room room) {
        return placeReactionRepository
                .countActiveByRoomAndReaction(room, PlaceReactionType.ABSTAIN)
                .stream()
                .collect(
                        Collectors.toMap(
                                PlaceReactionRepository.PlaceReactionCount::getPlaceId,
                                PlaceReactionRepository.PlaceReactionCount::getCount));
    }

    private PlaceCandidateItem toItem(
            PlaceCandidate candidate,
            List<MemberRef> agreedBy,
            List<MemberRef> nopedBy,
            long abstainCount,
            long commentCount,
            long activeMemberCount) {
        return new PlaceCandidateItem(
                candidate.getId(),
                candidate.getGooglePlaceId(),
                candidate.getName(),
                candidate.getAddress(),
                candidate.getPlaceType(),
                PlaceDetailResponse.CategoryLabel.of(
                        PlaceCategory.fromGoogleType(candidate.getPlaceType())),
                PlaceStage.of(candidate.isConfirmed(), agreedBy.size(), activeMemberCount),
                agreedBy.size(),
                agreedBy,
                nopedBy.size(),
                nopedBy,
                toMemberRef(candidate.getSuggestedBy()),
                candidate.getConfirmedAt(),
                abstainCount,
                candidate.getVotingDeadlineAt(),
                candidate.getDeadlineProcessedAt(),
                candidate.canConfirm(agreedBy.size(), nopedBy.size(), activeMemberCount),
                commentCount);
    }

    private MemberRef toMemberRef(RoomMember member) {
        return new MemberRef(member.getId(), member.getUser().getName());
    }

    private long candidateLimitOf(Room room) {
        long days = ChronoUnit.DAYS.between(room.getStartDate(), room.getEndDate()) + 1;
        return days * CANDIDATES_PER_DAY;
    }
}
