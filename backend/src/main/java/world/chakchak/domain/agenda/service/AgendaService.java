package world.chakchak.domain.agenda.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.agenda.dto.AddOptionRequest;
import world.chakchak.domain.agenda.dto.AgendaDetailResponse;
import world.chakchak.domain.agenda.dto.AgendaDetailResponse.OptionResult;
import world.chakchak.domain.agenda.dto.AgendaListResponse;
import world.chakchak.domain.agenda.dto.CreateAgendaRequest;
import world.chakchak.domain.agenda.dto.MemberRef;
import world.chakchak.domain.agenda.dto.OptionRef;
import world.chakchak.domain.agenda.dto.VoteRequest;
import world.chakchak.domain.agenda.entity.AgendaItem;
import world.chakchak.domain.agenda.entity.AgendaOption;
import world.chakchak.domain.agenda.entity.AgendaStatus;
import world.chakchak.domain.agenda.entity.AgendaSubject;
import world.chakchak.domain.agenda.entity.FinalPlanChoice;
import world.chakchak.domain.agenda.entity.Vote;
import world.chakchak.domain.agenda.errorcode.AgendaErrorCode;
import world.chakchak.domain.agenda.repository.AgendaItemRepository;
import world.chakchak.domain.agenda.repository.AgendaOptionRepository;
import world.chakchak.domain.agenda.repository.VoteRepository;
import world.chakchak.domain.comment.dto.CommentListResponse;
import world.chakchak.domain.comment.dto.CommentRequest;
import world.chakchak.domain.comment.dto.CommentResponse;
import world.chakchak.domain.comment.service.CommentService;
import world.chakchak.domain.place.service.PlaceDeadlineService;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.errorcode.RoomErrorCode;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;
import world.chakchak.domain.survey.entity.SurveyResponse;
import world.chakchak.domain.survey.service.SurveyResponseService;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

/**
 * 안건 조회(V-01 목록, V-02 상세), 투표(V-03), 안건 코멘트(V-05 목록, V-06 작성), 다음 회차 열기(V-04), 예산 선지 추가·삭제(V-07,
 * V-08), 자유 안건 열기(V-09), 최종 확정 투표 열기(C-01), 7-1 만장일치 판정.
 *
 * <p>조회는 방 잠금을 잡지 않는다. 투표, 다음 회차 열기, 선지 추가·삭제는 방 잠금을 첫 쿼리로 잡는다. 판정은 방 잠금을 잡은 호출자의 트랜잭션 안에서만 부를 수
 * 있다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AgendaService {

    private static final List<AgendaSubject> SURVEY_SUBJECTS =
            List.of(AgendaSubject.BUDGET, AgendaSubject.STAY, AgendaSubject.PACE);

    private final RoomService roomService;
    private final RoomMemberService roomMemberService;
    private final CommentService commentService;
    private final AgendaItemRepository agendaItemRepository;
    private final AgendaOptionRepository agendaOptionRepository;
    private final VoteRepository voteRepository;
    private final SurveyResponseService surveyResponseService;
    private final PlaceDeadlineService placeDeadlineService;
    private final AgendaChangePublisher agendaChangePublisher;
    private final Clock clock;

    /** 방의 안건 전체 목록 (V-01). 필터 없이 모두 돌려주고 걸러 보기는 프론트가 한다. */
    public AgendaListResponse getAgendas(Long roomId, Long userId) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);

        // 정렬(명세 V-01): 투표 중인 안건을 마감 임박 순으로 먼저, 끝난 안건을 최근 순으로 뒤에 붙인다
        List<AgendaItem> agendas = new ArrayList<>();
        agendas.addAll(
                agendaItemRepository.findAllByRoomIdAndStatusOrderByDeadlineAtAscIdAsc(
                        roomId, AgendaStatus.VOTING));
        agendas.addAll(
                agendaItemRepository.findAllByRoomIdAndStatusNotOrderByCreatedAtDescIdDesc(
                        roomId, AgendaStatus.VOTING));
        if (agendas.isEmpty()) {
            return new AgendaListResponse(List.of());
        }

        List<Long> agendaIds = agendas.stream().map(AgendaItem::getId).toList();
        Map<Long, List<Vote>> votesByAgenda =
                voteRepository.findAllByAgendaItemIdIn(agendaIds).stream()
                        .collect(Collectors.groupingBy(v -> v.getAgendaItem().getId()));

        Map<Long, OptionRef> resolvedOptions = resolvedOptions(agendas);
        // 방의 안건을 모두 읽었으므로 같은 주제(자유 안건은 제목까지)의 최신 회차를 따로 조회하지 않고 여기서 구한다
        Map<List<Object>, Integer> latestRounds =
                agendas.stream()
                        .collect(
                                Collectors.toMap(
                                        AgendaService::roundKey, AgendaItem::getRound, Math::max));
        LocalDateTime now = LocalDateTime.now(clock);

        List<AgendaListResponse.Item> summaries =
                agendas.stream()
                        .map(a -> {
                            List<Vote> votes = votesByAgenda.getOrDefault(a.getId(), List.of());
                            boolean latestRound = latestRounds.get(roundKey(a)) == a.getRound();
                            return AgendaListResponse.Item.of(
                                    a,
                                    votes.size(),
                                    a.isEligible(me),
                                    myOptionId(votes, me),
                                    // Map.of()는 get(null)에서 NPE를 던지므로 결정되지 않은 안건은 먼저 거른다
                                    a.getResolvedOptionId() == null
                                            ? null
                                            : resolvedOptions.get(a.getResolvedOptionId()),
                                    acceptableOptionId(a, votes, latestRound, now));
                        })
                        .toList();
        return new AgendaListResponse(summaries);
    }

    /** 안건 상세와 선택지별 투표자 (V-02) */
    public AgendaDetailResponse getAgenda(Long roomId, Long agendaId, Long userId) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        AgendaItem agenda = getAgendaInRoom(roomId, agendaId);
        return toDetail(agenda, me);
    }

    /** 안건 코멘트 목록 (V-05) */
    public CommentListResponse getComments(Long roomId, Long agendaId, Long userId) {
        roomMemberService.getActiveMember(roomId, userId);
        getAgendaInRoom(roomId, agendaId);
        return new CommentListResponse(commentService.getOnAgenda(agendaId));
    }

    /**
     * 안건 코멘트를 남긴다 (V-06). 안건이 이미 마감됐어도 남길 수 있다.
     *
     * <p>코멘트는 안건·방 상태를 바꾸지 않으므로 방 잠금을 잡지 않는다 (명세 V-06).
     */
    @Transactional
    public CommentResponse addComment(
            Long roomId, Long agendaId, Long userId, CommentRequest request) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        // 명세 2-1: 코멘트는 확정 전 단계(SURVEYING·PLANNING·REVIEWING)에서만 받는다
        RoomStatus status = me.getRoom().getStatus();
        if (status != RoomStatus.SURVEYING
                && status != RoomStatus.PLANNING
                && status != RoomStatus.REVIEWING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }
        AgendaItem agenda = getAgendaInRoom(roomId, agendaId);
        // comment.created SSE는 CommentService가 보낸다
        return CommentResponse.from(commentService.addOnAgenda(agenda, me, request.body()));
    }

    /**
     * 투표하거나 표를 바꾼다 (V-03). 표가 들어올 때마다 7-1로 판정해, 결정되면 방 상태까지 같은 트랜잭션에서 반영한다.
     *
     * <p>방 잠금을 첫 쿼리로 잡아 같은 방의 투표·퇴장·마감이 한 줄로 처리된다. 그래서 마지막 두 표가 동시에 들어와도 판정은 한 번만 일어난다.
     */
    @Transactional
    public AgendaDetailResponse vote(Long roomId, Long agendaId, Long userId, VoteRequest request) {
        Room room = roomService.getForUpdate(roomId);
        // 잠금을 기다린 뒤의 시각으로 마감을 판단하고 기록한다. 잠금 전에 구하면 기다린 사이에 지난 마감을 놓친다
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        AgendaItem agenda = getVotableAgenda(room, agendaId, me, now);
        AgendaOption option =
                agendaOptionRepository
                        .findByIdAndAgendaItemId(request.optionId(), agendaId)
                        .orElseThrow(
                                () -> new BusinessException(AgendaErrorCode.OPTION_NOT_IN_AGENDA));
        // 최종 확정은 "형식은 만장일치, 불만은 코멘트로". 반대할 때는 이유를 남겨야 한다
        boolean reject = option.isReject();
        if (reject && (request.comment() == null || request.comment().isBlank())) {
            throw new BusinessException(AgendaErrorCode.REJECT_COMMENT_REQUIRED);
        }

        voteRepository
                .findByAgendaItemIdAndMemberId(agendaId, me.getId())
                .ifPresentOrElse(
                        mine -> mine.change(option, now),
                        () -> voteRepository.save(Vote.create(agenda, option, me, now)));
        if (reject) {
            commentService.addOnAgenda(agenda, me, request.comment());
        }

        // 결정되면 그 기록은 판정이 남긴다. 표 하나하나는 기록하지 않고 표 수만 알린다
        judge(room, me, agenda, now);
        AgendaDetailResponse detail = toDetail(agenda, me);
        agendaChangePublisher.voteUpdated(roomId, detail);
        return detail;
    }

    /**
     * 진행 중인 안건에 낸 내 표를 취소한다. 낸 표가 없어도 성공한다.
     *
     * <p>표가 줄기만 하므로 이 취소로 안건이 결정되지는 않아 7-1 판정은 하지 않는다.
     */
    @Transactional
    public AgendaDetailResponse cancelVote(Long roomId, Long agendaId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        AgendaItem agenda = getVotableAgenda(room, agendaId, me, now);

        Optional<Vote> mine = voteRepository.findByAgendaItemIdAndMemberId(agendaId, me.getId());
        if (mine.isEmpty()) {
            return toDetail(agenda, me);
        }

        voteRepository.delete(mine.get());
        voteRepository.flush();
        AgendaDetailResponse detail = toDetail(agenda, me);
        agendaChangePublisher.voteUpdated(roomId, detail);
        return detail;
    }

    private AgendaItem getVotableAgenda(
            Room room, Long agendaId, RoomMember me, LocalDateTime now) {
        // 명세 2-1: 투표는 설문 안건을 정하는 SURVEYING과 최종 확정 투표 중인 REVIEWING에서 받는다.
        // 자유 안건은 일정을 짜는 PLANNING에서도 열리므로 그때도 받는다 (V-09)
        RoomStatus status = room.getStatus();
        if (status != RoomStatus.SURVEYING
                && status != RoomStatus.REVIEWING
                && status != RoomStatus.PLANNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        AgendaItem agenda = getAgendaInRoom(room.getId(), agendaId);
        if (status == RoomStatus.PLANNING && agenda.getSubject() != AgendaSubject.CUSTOM) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }
        if (!agenda.isOpenAt(now)) {
            throw new BusinessException(AgendaErrorCode.AGENDA_CLOSED);
        }
        if (!agenda.isEligible(me)) {
            throw new BusinessException(AgendaErrorCode.NOT_ELIGIBLE_VOTER);
        }
        return agenda;
    }

    /**
     * 7-1 만장일치 판정. 표가 들어왔거나(V-03) 자격자가 줄었을 때(R-06) 안건을 결정할 수 있는지 보고, 결정되면 방 상태까지 반영한다.
     *
     * <p>방 잠금({@code RoomService.getForUpdate})을 잡은 트랜잭션 안에서, 잠금으로 읽은 방을 넘겨 부른다. 안건 결정과 방 상태 변경이 같은
     * 트랜잭션에서 일어나야 "안건은 동의로 끝났는데 방은 REVIEWING" 같은 어긋남이 남지 않는다.
     *
     * @param actor 결정을 일으킨 멤버. 퇴장(R-06)의 결과처럼 시스템이 한 일이면 null이다. 방 활동 기록의 행위자가 된다.
     * @return 이번 호출로 안건이 결정됐으면 true
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean judge(Room lockedRoom, RoomMember actor, AgendaItem agenda, LocalDateTime now) {
        Optional<AgendaOption> decided =
                agenda.decidableOption(voteRepository.findAllByAgendaItemId(agenda.getId()));
        if (decided.isEmpty()) {
            return false;
        }
        AgendaOption option = decided.get();
        agenda.resolve(option, now);
        applyResolved(lockedRoom, actor, agenda, option, now);
        return true;
    }

    /**
     * 안건이 미결(EXPIRED)로 끝난 뒤 방 상태를 반영한다. 최종 확정이면 방이 PLANNING으로 돌아가고, 미확정·미처리 장소 후보의 투표 기한을 연장한다. 설문
     * 안건은 다음 회차(V-04)를 기다리므로 방은 SURVEYING에 머문다. (R-06 total_voter 0, 13-2 마감)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyExpired(Room lockedRoom, AgendaItem agenda, LocalDateTime now) {
        if (agenda.getStatus() != AgendaStatus.EXPIRED) {
            throw new IllegalStateException("미결 마감된 안건이 아닙니다: agendaId=" + agenda.getId());
        }
        if (agenda.getSubject() == AgendaSubject.FINAL_PLAN) {
            returnToPlanning(lockedRoom, agenda, now);
        }
    }

    /** 마감 시각이 지난 투표 중 안건이 있는 방을 찾는다 (13-2). 출발일 00:00(D-DAY)이 된 방은 최종 집계 대상이라 뺀다. */
    public List<Long> findRoomIdsWithOverdueAgendas() {
        LocalDateTime now = LocalDateTime.now(clock);
        return agendaItemRepository.findRoomIdsWithOverdueAgendas(
                AgendaStatus.VOTING, now, now.toLocalDate());
    }

    /**
     * 방의 기한 지난 안건을 미결(EXPIRED)로 끝낸다 (13-2). 최종 확정이면 방이 PLANNING으로 돌아가고, 설문 안건은 다음 회차(V-04)를 기다린다.
     *
     * <p>방을 잠근 뒤 안건을 다시 읽으므로, 그 사이 마지막 표로 결정된 안건은 건드리지 않는다.
     */
    @Transactional
    public void expireOverdueAgendas(Long roomId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        List<AgendaItem> votingAgendas =
                agendaItemRepository.findAllByRoomIdAndStatus(roomId, AgendaStatus.VOTING);
        for (AgendaItem agenda : votingAgendas) {
            if (!agenda.isExpirableAt(now)) {
                continue;
            }
            agenda.expire();
            applyExpired(room, agenda, now);
            agendaChangePublisher.expired(null, agenda);
        }
    }

    /** D-DAY 최종 집계 대상 방을 찾는다. */
    public List<Long> findRoomIdsAtFinalTally() {
        return roomService.findRoomIdsAtFinalTally(LocalDateTime.now(clock));
    }

    /**
     * 출발일 00:00(D-DAY)이 된 조율 방의 남은 안건을 활동 멤버가 낸 표로 결정하고, 그래도 확정되지 않은 방을 만료한다.
     *
     * <p>D-DAY부터는 최종 확정 투표를 열 수 없어, 집계 뒤에도 PLANNING인 방(최종 투표를 안 열었거나, 반대·미결로 돌아왔거나, 이번 집계로 설문 조율이
     * 끝난 방)은 EXPIRED로 닫는다. 집계가 끝나면 방이 FINALIZED·EXPIRED로 바뀌어 같은 방을 다시 처리하지 않는다.
     */
    @Transactional
    public void runFinalTally(Long roomId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        // 자유 방은 확정 단계가 없어 출발일이 지나도 PLANNING 그대로 쓴다
        if (!room.isCoordinated() || AgendaItem.canOpenAt(room, now)) {
            return;
        }
        if (room.getStatus() == RoomStatus.SURVEYING) {
            tallySurveyAgendas(room, now);
        } else if (room.getStatus() == RoomStatus.REVIEWING) {
            tallyFinalPlan(room, now);
        }
        if (room.getStatus() == RoomStatus.PLANNING) {
            expireRoom(room);
        }
    }

    // 세 항목이 모두 결정되면 PLANNING(곧이어 만료), 설문 미마감·표 0개·1위 동점인 항목이 있으면 방이 EXPIRED다
    private void tallySurveyAgendas(Room room, LocalDateTime now) {
        boolean allResolved = room.getSurveyClosedAt() != null;
        for (AgendaSubject subject : SURVEY_SUBJECTS) {
            Optional<AgendaItem> latest =
                    agendaItemRepository.findTopByRoomIdAndSubjectOrderByRoundDesc(
                            room.getId(), subject);
            if (latest.isEmpty()) {
                allResolved = false;
                continue;
            }
            // 정하지 못한 항목이 있어도 단독 1위가 있는 다른 항목은 결정해 기록을 남기도록 끝까지 돈다
            allResolved &= tallySurveyAgenda(latest.get(), now);
        }
        if (allResolved) {
            room.startPlanning();
            agendaChangePublisher.coordinationCompleted(room, null);
        } else {
            expireRoom(room);
        }
    }

    private void expireRoom(Room room) {
        // 닫힌 방에 투표 중인 자유 안건을 남기지 않는다. 시스템이 끝낸 것이라 행위자는 없다
        expireVotingCustomAgendas(null, room.getId());
        room.expire();
        agendaChangePublisher.roomExpired(room);
    }

    private boolean tallySurveyAgenda(AgendaItem agenda, LocalDateTime now) {
        if (agenda.getStatus() == AgendaStatus.RESOLVED) {
            return true;
        }
        Optional<AgendaOption> winner = agenda.finalTallyOption(activeMemberVotes(agenda));
        if (winner.isPresent()) {
            agenda.resolveByFinalTally(winner.get(), now);
            agendaChangePublisher.resolved(null, agenda, winner.get());
            return true;
        }
        // 이미 미결로 끝난 회차는 그때 기록을 남겼다
        if (agenda.getStatus() == AgendaStatus.VOTING) {
            agenda.expire();
            agendaChangePublisher.expired(null, agenda);
        }
        return false;
    }

    private void tallyFinalPlan(Room room, LocalDateTime now) {
        AgendaItem agenda =
                agendaItemRepository
                        .findTopByRoomIdAndSubjectOrderByRoundDesc(
                                room.getId(), AgendaSubject.FINAL_PLAN)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "최종 투표 안건이 없습니다: roomId=" + room.getId()));
        // 마지막 멤버가 나가면 안건만 미결이 되고 방은 REVIEWING에 남는다 (R-06)
        if (agenda.getStatus() == AgendaStatus.EXPIRED) {
            applyExpired(room, agenda, now);
            return;
        }
        Optional<AgendaOption> winner = agenda.finalTallyOption(activeMemberVotes(agenda));
        if (winner.isPresent()) {
            agenda.resolveByFinalTally(winner.get(), now);
            applyResolved(room, null, agenda, winner.get(), now);
            return;
        }
        agenda.expire();
        applyExpired(room, agenda, now);
        agendaChangePublisher.expired(null, agenda);
    }

    // 미결로 끝난 회차에는 나간 멤버의 표가 남아 있다. 떠난 사람의 표로 결과를 정하지 않는다
    private List<Vote> activeMemberVotes(AgendaItem agenda) {
        return withoutLeftMembers(voteRepository.findAllByAgendaItemId(agenda.getId()));
    }

    /**
     * 설문이 마감되면 예산·숙소 타입·이동 강도의 1회차 안건을 연다 (5-1). 설문 마감을 판정한 쪽(S-02 마지막 제출, R-06 퇴장, 13-1 의견 마감
     * 스케줄러)이 방 잠금을 잡은 채 {@code Room.closeSurveyIfReady}가 true일 때 부른다.
     *
     * <ul>
     *   <li>선지는 마감 전에 낸 설문 답으로 만든다 (명세 6-1). 선지가 하나뿐이면 만장일치라 투표 없이 바로 결정한다.
     *   <li>세 항목이 모두 만장일치면 방을 바로 PLANNING으로 넘긴다 (5-2).
     *   <li>출발일 00:00(D-DAY)이 지났으면 안건을 열지 않는다. 퇴장·설문 제출 요청까지 실패시키지 않으려는 것이고, 그 방은 D-DAY 최종
     *       집계(13-3)가 처리한다.
     * </ul>
     *
     * <p>퇴장(R-06)에서는 {@link #memberLeft} 다음에 불러야 한다. 먼저 부르면 방금 연 안건에서 나간 멤버를 자격자로 보고 total_voter를 한
     * 번 더 줄인다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void openSurveyAgendas(Room lockedRoom, LocalDateTime now) {
        LocalDateTime closedAt = lockedRoom.getSurveyClosedAt();
        if (lockedRoom.getStatus() != RoomStatus.SURVEYING || closedAt == null) {
            throw new IllegalStateException("설문이 마감되지 않은 방입니다: roomId=" + lockedRoom.getId());
        }
        if (agendaItemRepository
                .findTopByRoomIdAndSubjectOrderByRoundDesc(lockedRoom.getId(), AgendaSubject.BUDGET)
                .isPresent()) {
            throw new IllegalStateException("이미 설문 안건이 열린 방입니다: roomId=" + lockedRoom.getId());
        }
        if (!AgendaItem.canOpenAt(lockedRoom, now)) {
            // 안건은 열지 않아도 설문은 마감됐다
            agendaChangePublisher.surveyClosed(lockedRoom, 0);
            return;
        }

        // 명세 6-1: 판정은 마감 전에 낸 응답만으로 한다
        List<SurveyResponse> answers =
                surveyResponseService.getActiveMemberResponses(lockedRoom.getId()).stream()
                        .filter(answer -> !answer.getSubmittedAt().isAfter(closedAt))
                        .toList();
        long totalVoter = roomMemberService.countActiveMembers(lockedRoom.getId());

        int votingCount = 0;
        for (AgendaSubject subject : SURVEY_SUBJECTS) {
            AgendaItem agenda =
                    agendaItemRepository.save(
                            AgendaItem.openFirstRound(lockedRoom, subject, totalVoter, now));
            List<AgendaOption> options = surveyOptions(agenda, answers);
            if (options.isEmpty()) {
                // 마감 조건이 "제출 1건 이상"이라 여기까지 오면 호출 버그다
                throw new IllegalStateException(
                        "설문 답이 없어 선지를 만들 수 없습니다: roomId=" + lockedRoom.getId());
            }
            agendaOptionRepository.saveAll(options);
            if (options.size() == 1) {
                agenda.resolveWithoutVote(options.getFirst(), now);
            } else {
                votingCount++;
            }
        }
        // 만장일치로 바로 결정된 안건과 투표가 열린 안건을 따로 남기지 않고 설문 마감 한 줄로 묶는다
        agendaChangePublisher.surveyClosed(lockedRoom, votingCount);
        if (votingCount == 0) {
            lockedRoom.startPlanning();
            agendaChangePublisher.coordinationCompleted(lockedRoom, null);
        }
    }

    /** 설문 답에서 이 안건 주제의 값만 꺼내 선지를 만든다. 1회차라 직전 회차에서 옮길 선지는 없다. */
    private static List<AgendaOption> surveyOptions(
            AgendaItem agenda, List<SurveyResponse> answers) {
        return switch (agenda.getSubject()) {
            case BUDGET ->
                    AgendaOption.budgetOptions(
                            agenda,
                            answers.stream().map(SurveyResponse::getBudget).toList(),
                            List.of());
            case STAY ->
                    AgendaOption.stayOptions(
                            agenda, answers.stream().map(SurveyResponse::getStayType).toList());
            case PACE ->
                    AgendaOption.paceOptions(
                            agenda, answers.stream().map(SurveyResponse::getPace).toList());
            case FINAL_PLAN, CUSTOM ->
                    throw new IllegalStateException(agenda.getSubject() + "는 설문 안건이 아닙니다.");
        };
    }

    /**
     * 멤버가 나가면 진행 중인 안건에서 그 멤버의 표를 지우고 자격자 수를 줄인 뒤 7-1로 다시 판정한다 (R-06). 결정·미결로 끝난 안건의 표는 기록으로 남긴다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void memberLeft(Room lockedRoom, RoomMember member, LocalDateTime now) {
        boolean activeMembersRemain = roomMemberService.countActiveMembers(lockedRoom.getId()) > 0;
        List<AgendaItem> votingAgendas =
                agendaItemRepository.findAllByRoomIdAndStatus(
                        lockedRoom.getId(), AgendaStatus.VOTING);
        for (AgendaItem agenda : votingAgendas) {
            if (!agenda.isEligible(member)) {
                continue;
            }
            // 나간 멤버의 표가 남으면 남은 멤버끼리 합의해도 만장일치가 되지 않는다
            voteRepository.deleteByAgendaItemIdAndMemberId(agenda.getId(), member.getId());
            agenda.removeVoter();
            // 나간 멤버가 원한 결과가 아니라 시스템이 다시 판정한 결과라 행위자를 남기지 않는다
            if (agenda.getStatus() == AgendaStatus.EXPIRED) {
                if (activeMembersRemain) {
                    applyExpired(lockedRoom, agenda, now);
                    agendaChangePublisher.expired(null, agenda);
                }
            } else if (activeMembersRemain) {
                judge(lockedRoom, null, agenda, now);
            }
        }
    }

    private void applyResolved(
            Room lockedRoom,
            RoomMember actor,
            AgendaItem agenda,
            AgendaOption option,
            LocalDateTime now) {
        // 자유 안건의 결과는 기록만 남긴다. 설문 조율 완료(5-2)나 방 상태와는 상관없다
        if (agenda.getSubject() == AgendaSubject.CUSTOM) {
            agendaChangePublisher.resolved(actor, agenda, option);
            return;
        }
        if (agenda.getSubject() == AgendaSubject.FINAL_PLAN) {
            if (option.isReject()) {
                returnToPlanning(lockedRoom, agenda, now);
                agendaChangePublisher.resolved(actor, agenda, option);
            } else {
                lockedRoom.finalizePlan(now);
                // 동의로 끝난 최종 확정은 곧 계획 확정이라 한 줄만 남긴다
                agendaChangePublisher.planFinalized(lockedRoom, actor);
            }
            return;
        }
        agendaChangePublisher.resolved(actor, agenda, option);
        if (allSurveySubjectsResolved(lockedRoom.getId())) {
            lockedRoom.startPlanning();
            agendaChangePublisher.coordinationCompleted(lockedRoom, actor);
        }
    }

    // REVIEWING 중에는 장소 반응·확정이 막혀 있으므로 PLANNING으로 복귀할 때 그 기간만큼 미확정·미처리 후보의 기한을 연장한다
    private void returnToPlanning(Room lockedRoom, AgendaItem finalPlanAgenda, LocalDateTime now) {
        lockedRoom.returnToPlanning();
        placeDeadlineService.extendDeadlinesForReviewing(
                lockedRoom, finalPlanAgenda.getCreatedAt(), now);
    }

    // 5-2: 예산·숙소·이동 강도의 가장 최근 회차가 모두 RESOLVED면 설문 조율이 끝난 것이다
    private boolean allSurveySubjectsResolved(Long roomId) {
        return SURVEY_SUBJECTS.stream()
                .allMatch(subject ->
                        agendaItemRepository
                                .findTopByRoomIdAndSubjectOrderByRoundDesc(roomId, subject)
                                .map(latest -> latest.getStatus() == AgendaStatus.RESOLVED)
                                .orElse(false));
    }

    private AgendaItem getAgendaInRoom(Long roomId, Long agendaId) {
        return agendaItemRepository
                .findByIdAndRoomId(agendaId, roomId)
                .orElseThrow(() -> new BusinessException(AgendaErrorCode.AGENDA_NOT_FOUND));
    }

    /** 상세 응답 조립. V-03 투표, V-04 다음 회차의 응답에서도 쓴다. */
    private AgendaDetailResponse toDetail(AgendaItem agenda, RoomMember me) {
        List<AgendaOption> options =
                agendaOptionRepository.findAllByAgendaItemIdOrderByDisplayIndexAsc(agenda.getId());
        List<Vote> votes = voteRepository.findAllByAgendaItemId(agenda.getId());
        Map<Long, List<MemberRef>> votersByOption =
                votes.stream()
                        .collect(
                                Collectors.groupingBy(
                                        v -> v.getAgendaOption().getId(),
                                        Collectors.mapping(
                                                v -> MemberRef.from(v.getMember()),
                                                Collectors.toList())));

        List<OptionResult> results =
                options.stream()
                        .map(o ->
                                toOptionResult(
                                        o, votersByOption.getOrDefault(o.getId(), List.of())))
                        .toList();

        return AgendaDetailResponse.of(
                agenda,
                votes.size(),
                agenda.isEligible(me),
                myOptionId(votes, me),
                acceptableOptionId(agenda, votes),
                results);
    }

    // 같은 주제의 회차를 묶는 키. 자유 안건은 subject가 모두 CUSTOM이라 제목까지 본다
    private static List<Object> roundKey(AgendaItem agenda) {
        return List.of(agenda.getSubject(), agenda.getTitle());
    }

    // 상세 하나만 볼 때는 최신 회차인지 조회해서 판단한다. 결정됐거나 최종 확정이면 확정할 일이 없어 조회하지 않는다
    private Long acceptableOptionId(AgendaItem agenda, List<Vote> votes) {
        if (agenda.getStatus() == AgendaStatus.RESOLVED || !agenda.getSubject().isReopenable()) {
            return null;
        }
        return acceptableOptionId(agenda, votes, isLatestRound(agenda), LocalDateTime.now(clock));
    }

    /** 지금 이 안건을 미투표자를 뺀 만장일치로 확정(V-10)할 수 있으면 그 선지 id. 프론트가 확정 버튼을 켜고 끄는 데 쓴다. */
    private static Long acceptableOptionId(
            AgendaItem agenda, List<Vote> votes, boolean latestRound, LocalDateTime now) {
        if (!latestRound
                || !AgendaItem.canOpenAt(agenda.getRoom(), now)
                || !roundsChangeableIn(agenda.getRoom().getStatus(), agenda.getSubject())) {
            return null;
        }
        return agenda.majorityAgreedOption(withoutLeftMembers(votes))
                .map(AgendaOption::getId)
                .orElse(null);
    }

    private boolean isLatestRound(AgendaItem agenda) {
        return agendaItemRepository
                .findTopByRoomIdAndSubjectAndTitleOrderByRoundDesc(
                        agenda.getRoom().getId(), agenda.getSubject(), agenda.getTitle())
                .map(latest -> latest.getId().equals(agenda.getId()))
                .orElse(true);
    }

    // 명세 2-1: 설문 안건의 회차는 설문 조율 구간(SURVEYING)에서만, 자유 안건은 SURVEYING·PLANNING에서 다룬다 (V-04, V-10)
    private static boolean roundsChangeableIn(RoomStatus roomStatus, AgendaSubject subject) {
        if (subject == AgendaSubject.CUSTOM) {
            return roomStatus == RoomStatus.SURVEYING || roomStatus == RoomStatus.PLANNING;
        }
        return subject.isSurvey() && roomStatus == RoomStatus.SURVEYING;
    }

    private static List<Vote> withoutLeftMembers(List<Vote> votes) {
        return votes.stream().filter(vote -> vote.getMember().getLeftAt() == null).toList();
    }

    private static OptionResult toOptionResult(AgendaOption option, List<MemberRef> voters) {
        MemberRef proposedBy =
                option.getProposedBy() == null ? null : MemberRef.from(option.getProposedBy());
        return new OptionResult(
                option.getId(),
                option.getLabel(),
                option.getValue(),
                voters.size(),
                voters,
                proposedBy);
    }

    /** 결정된 선지를 한 번에 읽는다. RESOLVED 안건이 없으면 조회하지 않는다. */
    private Map<Long, OptionRef> resolvedOptions(List<AgendaItem> agendas) {
        List<Long> ids =
                agendas.stream()
                        .map(AgendaItem::getResolvedOptionId)
                        .filter(Objects::nonNull)
                        .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return agendaOptionRepository.findAllById(ids).stream()
                .map(OptionRef::from)
                .collect(Collectors.toMap(OptionRef::optionId, Function.identity()));
    }

    private static Long myOptionId(List<Vote> votes, RoomMember me) {
        return votes.stream()
                .filter(v -> v.getMember().getId().equals(me.getId()))
                .map(v -> v.getAgendaOption().getId())
                .findFirst()
                .orElse(null);
    }

    /**
     * 예산 안건에 내가 생각하는 금액을 선지로 추가한다 (V-07). 금액은 만원 단위로 반올림해 저장하고, 선지 목록의 맨 뒤에 붙인다.
     *
     * <p>선지가 늘어도 기존 표는 그대로이고 결정도 바뀌지 않으므로 7-1 판정은 하지 않는다. 같은 금액을 두 명이 동시에 올려도 방 잠금으로 한 명씩 처리되어 두
     * 번째는 OPTION_ALREADY_EXISTS가 된다.
     */
    @Transactional
    public AgendaDetailResponse addBudgetOption(
            Long roomId, Long agendaId, Long userId, AddOptionRequest request) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        // 명세 2-1: 예산 선지는 설문 조율 구간(SURVEYING)에서만 추가한다
        if (room.getStatus() != RoomStatus.SURVEYING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        AgendaItem agenda = getAgendaInRoom(roomId, agendaId);
        if (agenda.getSubject() != AgendaSubject.BUDGET) {
            throw new BusinessException(AgendaErrorCode.OPTION_NOT_ADDABLE);
        }
        if (!agenda.isOpenAt(now)) {
            throw new BusinessException(AgendaErrorCode.AGENDA_CLOSED);
        }
        if (!agenda.isEligible(me)) {
            throw new BusinessException(AgendaErrorCode.NOT_ELIGIBLE_VOTER);
        }
        // 회차마다 1인 1개. 내 선지를 지우면(V-08) 다시 추가할 수 있다
        if (agendaOptionRepository.existsByAgendaItemIdAndProposedById(agendaId, me.getId())) {
            throw new BusinessException(AgendaErrorCode.OPTION_ADD_LIMIT_EXCEEDED);
        }
        // 반올림하면 다른 금액도 같은 선지가 되므로 반올림한 값으로 중복을 확인한다
        String value = String.valueOf(AgendaOption.roundBudget(request.amount()));
        agendaOptionRepository
                .findByAgendaItemIdAndValue(agendaId, value)
                .ifPresent(existing -> {
                    throw new BusinessException(
                            AgendaErrorCode.OPTION_ALREADY_EXISTS,
                            Map.of("optionId", existing.getId()));
                });

        int nextIndex =
                agendaOptionRepository
                                .findAllByAgendaItemIdOrderByDisplayIndexAsc(agendaId)
                                .stream()
                                .mapToInt(AgendaOption::getDisplayIndex)
                                .max()
                                .orElse(-1)
                        + 1;
        try {
            agendaOptionRepository.saveAndFlush(
                    AgendaOption.budget(agenda, request.amount(), nextIndex, me));
        } catch (DataIntegrityViolationException e) {
            // 방 잠금으로 먼저 막으므로 여기까지 오는 것은 UNIQUE(agenda_id, value)가 마지막으로 막은 경우다
            throw new BusinessException(AgendaErrorCode.OPTION_ALREADY_EXISTS);
        }

        // change_log는 남기지 않는다 (명세 V-07). 늘어난 선지는 vote.updated의 선지 목록으로 알린다 (명세 11-1)
        AgendaDetailResponse detail = toDetail(agenda, me);
        agendaChangePublisher.voteUpdated(roomId, detail);
        return detail;
    }

    /**
     * 내가 추가한 예산 선지를 지운다 (V-08). 그 선지에 있던 내 표도 함께 지운다.
     *
     * <p>다른 멤버의 표가 있으면 지우지 않는다. 지우면 그 사람의 표가 몰래 사라지기 때문이다. 표가 줄기만 하므로 이 삭제로 안건이 결정되지는 않아 7-1 판정은 하지
     * 않는다. 지운 뒤에는 이 회차에 다시 1개를 추가할 수 있다(V-07).
     */
    @Transactional
    public AgendaDetailResponse deleteBudgetOption(
            Long roomId, Long agendaId, Long optionId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        // 명세 2-1: 예산 선지는 설문 조율 구간(SURVEYING)에서만 지운다
        if (room.getStatus() != RoomStatus.SURVEYING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        AgendaItem agenda = getAgendaInRoom(roomId, agendaId);
        if (!agenda.isOpenAt(now)) {
            throw new BusinessException(AgendaErrorCode.AGENDA_CLOSED);
        }
        AgendaOption option =
                agendaOptionRepository
                        .findByIdAndAgendaItemId(optionId, agendaId)
                        .orElseThrow(() -> new BusinessException(AgendaErrorCode.OPTION_NOT_FOUND));
        // 설문에서 나온 선지와 예산이 아닌 안건의 선지는 올린 사람이 없어 여기서 막힌다
        option.requireProposedBy(me);
        long othersVoteCount =
                voteRepository.countByAgendaOptionIdAndMemberIdNot(optionId, me.getId());
        if (othersVoteCount > 0) {
            throw new BusinessException(
                    AgendaErrorCode.OPTION_HAS_VOTES, Map.of("voteCount", othersVoteCount));
        }

        // 표가 선지를 참조하므로 내 표를 먼저 지운다
        voteRepository.deleteByAgendaOptionIdAndMemberId(optionId, me.getId());
        agendaOptionRepository.delete(option);

        // 줄어든 선지와 함께 지운 내 표도 vote.updated 하나로 알린다 (명세 11-1)
        AgendaDetailResponse detail = toDetail(agenda, me);
        agendaChangePublisher.voteUpdated(roomId, detail);
        return detail;
    }

    /**
     * 미결(EXPIRED)로 끝난 설문 안건이나 자유 안건의 다음 회차를 연다 (V-04). 자동으로 열리지 않고 멤버가 직접 연다. 투표 중(VOTING)이어도 기한을
     * 기다리지 않고 열 수 있고, 그러면 지금 회차는 미결로 닫히며 그 표는 다음 회차로 넘어가지 않는다. 마지막 표와 거의 동시에 누르면 방 잠금으로 한 쪽만 처리되어,
     * 표가 먼저면 결정된 안건이라 AGENDA_NOT_REOPENABLE이 된다.
     *
     * <p>투표 자격자는 지금 방에 남은 멤버 전원이다. 설문 안건의 선지는 남은 멤버의 설문 답과 직전 회차에 남은 멤버가 추가한 예산 선지로 다시 만든다. 남은 멤버 중
     * 이 항목에 답한 사람이 없으면 직전 회차 선지를 그대로 옮긴다. 자유 안건은 직전 회차 선지를 그대로 옮긴다. 두 명이 동시에 눌러도 방 잠금으로 한 명씩 처리되어 두
     * 번째는 AGENDA_ALREADY_REOPENED가 된다.
     */
    @Transactional
    public AgendaDetailResponse openNextRound(Long roomId, Long agendaId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        // 명세 2-1: 설문 안건의 다음 회차는 설문 조율 구간(SURVEYING)에서만 연다. 자유 안건은 SURVEYING·PLANNING이다
        // (자유 안건은 설문 마감 뒤에만 열리므로 SURVEYING이어도 설문은 이미 마감됐다)
        if (room.getStatus() != RoomStatus.SURVEYING && room.getStatus() != RoomStatus.PLANNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        AgendaItem previous = getAgendaInRoom(roomId, agendaId);
        if (room.getStatus() == RoomStatus.PLANNING
                && previous.getSubject() != AgendaSubject.CUSTOM) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }
        if (!previous.getSubject().isReopenable()
                || previous.getStatus() == AgendaStatus.RESOLVED) {
            throw new BusinessException(AgendaErrorCode.AGENDA_NOT_REOPENABLE);
        }
        // 자유 안건은 subject가 모두 CUSTOM이라 제목까지 봐야 같은 주제의 최신 회차를 찾는다
        AgendaItem latest =
                agendaItemRepository
                        .findTopByRoomIdAndSubjectAndTitleOrderByRoundDesc(
                                roomId, previous.getSubject(), previous.getTitle())
                        .orElse(previous);
        if (!latest.getId().equals(previous.getId())) {
            throw new BusinessException(
                    AgendaErrorCode.AGENDA_ALREADY_REOPENED, Map.of("agendaId", latest.getId()));
        }

        boolean closedEarly = previous.getStatus() == AgendaStatus.VOTING;
        AgendaItem next = previous.openNextRound(roomMemberService.countActiveMembers(roomId), now);
        try {
            agendaItemRepository.saveAndFlush(next);
        } catch (DataIntegrityViolationException e) {
            // 방 잠금으로 먼저 막으므로 여기까지 오는 것은 UNIQUE(plan_room_id, subject, title, round)가 마지막으로 막은 경우다
            throw new BusinessException(AgendaErrorCode.AGENDA_ALREADY_REOPENED);
        }
        agendaOptionRepository.saveAll(nextRoundOptions(roomId, previous, next));
        // 닫힌 회차도 기록해야 그 회차 카드를 보던 멤버의 화면이 다시 불러와 투표 버튼이 사라진다
        if (closedEarly) {
            agendaChangePublisher.expired(me, previous);
        }
        agendaChangePublisher.opened(me, next);

        return toDetail(next, me);
    }

    /**
     * 미투표자를 빼면 만장일치인 안건을 그 선지로 확정한다 (V-10). 자격자 과반이 투표했고 그 표가 모두 같을 때만 확정할 수 있다. 확정하지 않고 다음
     * 회차(V-04)를 열어 계속 정할 수도 있다.
     *
     * <p>투표 중(VOTING)이면 마감을 기다리지 않고, 마감으로 미결(EXPIRED)이 된 회차도 다음 회차가 열리기 전이면 확정할 수 있다. 활동 멤버 누구나 누를
     * 수 있고, 다음 회차 열기와 동시에 눌러도 방 잠금으로 한 쪽만 처리된다. 설문 안건 세 개가 모두 결정되면 방이 PLANNING으로 넘어간다 (5-2).
     */
    @Transactional
    public AgendaDetailResponse acceptMajority(Long roomId, Long agendaId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);

        AgendaItem agenda = getAgendaInRoom(roomId, agendaId);
        // 최종 확정은 반대 즉시 반려, 미투표 시 PLANNING 복귀 규칙을 따른다
        if (!agenda.getSubject().isReopenable()) {
            throw new BusinessException(AgendaErrorCode.AGENDA_NOT_ACCEPTABLE);
        }
        if (!roundsChangeableIn(room.getStatus(), agenda.getSubject())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }
        if (agenda.getStatus() == AgendaStatus.RESOLVED) {
            throw new BusinessException(AgendaErrorCode.AGENDA_CLOSED);
        }
        // D-DAY부터는 설문 안건을 최종 집계(13-3)가 정하고, 자유 안건은 더 다루지 않는다
        if (!AgendaItem.canOpenAt(room, now)) {
            throw new BusinessException(AgendaErrorCode.AGENDA_DEADLINE_PASSED);
        }
        AgendaItem latest =
                agendaItemRepository
                        .findTopByRoomIdAndSubjectAndTitleOrderByRoundDesc(
                                roomId, agenda.getSubject(), agenda.getTitle())
                        .orElse(agenda);
        if (!latest.getId().equals(agenda.getId())) {
            throw new BusinessException(
                    AgendaErrorCode.AGENDA_ALREADY_REOPENED, Map.of("agendaId", latest.getId()));
        }
        AgendaOption option =
                agenda.majorityAgreedOption(activeMemberVotes(agenda))
                        .orElseThrow(
                                () -> new BusinessException(AgendaErrorCode.AGENDA_NOT_ACCEPTABLE));

        agenda.resolveByMajority(option, now);
        applyResolved(room, me, agenda, option, now);
        AgendaDetailResponse detail = toDetail(agenda, me);
        // 이 안건 카드를 보던 다른 멤버의 화면이 다시 불러와 확정 버튼이 사라진다
        agendaChangePublisher.voteUpdated(roomId, detail);
        return detail;
    }

    private List<AgendaOption> nextRoundOptions(Long roomId, AgendaItem previous, AgendaItem next) {
        // 자유 안건은 설문과 상관없이 멤버가 적은 선지라 그대로 옮긴다
        if (next.getSubject() == AgendaSubject.CUSTOM) {
            return copyOptions(previous, next);
        }
        // 직전 회차에 남은 멤버가 추가한 예산 선지는 올린 사람을 유지해 옮긴다
        List<AgendaOption> carried =
                previous.getSubject() == AgendaSubject.BUDGET
                        ? agendaOptionRepository.findAllProposedByActiveMembers(previous.getId())
                        : List.of();
        // 설문 응답에서 이 주제의 값만 꺼내 넘긴다. 선지 규칙은 AgendaOption이 설문 엔티티를 모른 채 값으로만 정한다
        List<SurveyResponse> answers = surveyResponseService.getActiveMemberResponses(roomId);
        List<AgendaOption> built =
                switch (next.getSubject()) {
                    case BUDGET ->
                            AgendaOption.budgetOptions(
                                    next,
                                    answers.stream().map(SurveyResponse::getBudget).toList(),
                                    carried);
                    case STAY ->
                            AgendaOption.stayOptions(
                                    next,
                                    answers.stream().map(SurveyResponse::getStayType).toList());
                    case PACE ->
                            AgendaOption.paceOptions(
                                    next, answers.stream().map(SurveyResponse::getPace).toList());
                    case FINAL_PLAN, CUSTOM ->
                            throw new IllegalStateException(
                                    next.getSubject() + " 안건의 선지는 설문 답으로 만들지 않습니다.");
                };
        if (!built.isEmpty()) {
            return built;
        }
        // 남은 멤버 중 이 항목에 답한 사람이 없다. 투표를 이어갈 수 있게 직전 회차 선지를 그대로 옮긴다
        return copyOptions(previous, next);
    }

    private List<AgendaOption> copyOptions(AgendaItem previous, AgendaItem next) {
        List<AgendaOption> previousOptions =
                agendaOptionRepository.findAllByAgendaItemIdOrderByDisplayIndexAsc(
                        previous.getId());
        List<AgendaOption> copied = new ArrayList<>();
        previousOptions.forEach(option -> copied.add(option.copyTo(next, copied.size())));
        return copied;
    }

    /**
     * 설문 항목 밖의 주제로 자유 안건의 1회차를 연다 (V-09). 선지는 멤버가 적은 순서대로 두고, 연 사람의 표는 넣지 않는다.
     *
     * <ul>
     *   <li>설문이 마감된 뒤 안건을 정하는 단계(설문 마감 후 SURVEYING)와 일정 짜기(PLANNING)에서만 연다. 결과는 기록으로만 남고 방 상태를 바꾸지
     *       않는다.
     *   <li>제목과 선지는 앞뒤 공백을 지운다. 지운 뒤 비었거나 선지가 서로 같으면 INVALID_INPUT이다.
     *   <li>같은 방에 같은 제목의 자유 안건이 있으면 AGENDA_TITLE_DUPLICATED다. 다시 정하려면 그 안건의 다음 회차(V-04)를 연다.
     * </ul>
     *
     * <p>두 명이 같은 제목으로 동시에 열어도 방 잠금으로 한 명씩 처리되어 두 번째는 AGENDA_TITLE_DUPLICATED가 된다.
     */
    @Transactional
    public AgendaDetailResponse openCustomAgenda(
            Long roomId, Long userId, CreateAgendaRequest request) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        // 안건은 조율 방에만 있다
        if (!room.isCoordinated()) {
            throw new BusinessException(RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
        }
        // 설문 마감 전에는 열지 않는다. 설문 0건으로 방이 만료될 때 투표 중인 자유 안건이 남지 않게 한다
        boolean resolving =
                room.getStatus() == RoomStatus.SURVEYING && room.getSurveyClosedAt() != null;
        if (!resolving && room.getStatus() != RoomStatus.PLANNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        String title = request.title().strip();
        List<String> labels = request.options().stream().map(String::strip).toList();
        // @NotBlank는 trim() 기준이라 전각 공백(U+3000)만 있는 값이 통과한다. strip()한 뒤 다시 확인한다
        if (title.isEmpty()
                || labels.stream().anyMatch(String::isEmpty)
                || new HashSet<>(labels).size() != labels.size()) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        agendaItemRepository
                .findTopByRoomIdAndSubjectAndTitleOrderByRoundDesc(
                        roomId, AgendaSubject.CUSTOM, title)
                .ifPresent(existing -> {
                    throw new BusinessException(
                            AgendaErrorCode.AGENDA_TITLE_DUPLICATED,
                            Map.of("agendaId", existing.getId()));
                });

        AgendaItem agenda =
                AgendaItem.openCustom(
                        room, title, roomMemberService.countActiveMembers(roomId), now);
        try {
            agendaItemRepository.saveAndFlush(agenda);
        } catch (DataIntegrityViolationException e) {
            // 방 잠금과 위 조회로 먼저 막으므로 여기까지 오는 것은 UNIQUE(plan_room_id, subject, title, round)가 마지막으로 막은
            // 경우다
            throw new BusinessException(AgendaErrorCode.AGENDA_TITLE_DUPLICATED);
        }
        agendaOptionRepository.saveAll(AgendaOption.customOptions(agenda, labels));
        agendaChangePublisher.opened(me, agenda);

        return toDetail(agenda, me);
    }

    // 미결 기록이 최종 확정 열림 기록보다 먼저 남는다. 최종 투표를 연 멤버가 원인이라 행위자로 남긴다
    private void expireVotingCustomAgendas(RoomMember actor, Long roomId) {
        agendaItemRepository.findAllByRoomIdAndStatus(roomId, AgendaStatus.VOTING).stream()
                .filter(agenda -> agenda.getSubject() == AgendaSubject.CUSTOM)
                .forEach(agenda -> {
                    agenda.expire();
                    agendaChangePublisher.expired(actor, agenda);
                });
    }

    /**
     * 최종 확정 투표를 연다 (C-01). FINAL_PLAN 안건과 동의·반대 선지를 만들고, 연 사람의 동의 표를 넣고, 방을 REVIEWING으로 바꿔 보드를 잠근다.
     *
     * <p>방이 PLANNING이 되는 길은 설문 3항목이 모두 결정됐을 때(5-2)뿐이라, PLANNING인지만 보면 "설문 항목이 모두 결정됨" 조건도 충족된다.
     * 반대·미결로 PLANNING에 돌아온 뒤 다시 열면 다음 회차가 된다. 활동 멤버가 연 사람 혼자면 그 동의 표로 바로 만장일치가 되어 FINALIZED까지 간다.
     *
     * <p>최종 투표는 계획을 다 정했다는 뜻이라 자유 안건(V-09)과 함께 진행하지 않는다. 투표 중인 자유 안건은 여기서 미결로 끝내고, 반대로 PLANNING에
     * 돌아오면 다음 회차(V-04)로 다시 연다. PLANNING 방에는 투표 중인 설문 안건이 없어 자유 안건만 걸린다.
     */
    @Transactional
    public AgendaDetailResponse openFinalReview(Long roomId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        // 조율 방이 아닌 방은 일정 확정 단계가 없다. 열면 방이 REVIEWING으로 넘어가 모두의 일정이 잠긴다
        if (!room.isCoordinated()) {
            throw new BusinessException(RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
        }
        if (room.getStatus() != RoomStatus.PLANNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        int round =
                agendaItemRepository
                        .findTopByRoomIdAndSubjectOrderByRoundDesc(roomId, AgendaSubject.FINAL_PLAN)
                        .map(previous -> previous.getRound() + 1)
                        .orElse(1);
        // 같은 방의 요청은 방 잠금으로 한 줄로 처리되고, 열린 뒤에는 방이 REVIEWING이라 위에서 막혀 회차가 겹치지 않는다
        AgendaItem agenda =
                agendaItemRepository.save(
                        AgendaItem.openFinalReview(
                                room, round, roomMemberService.countActiveMembers(roomId), now));
        AgendaOption agree = AgendaOption.finalPlan(agenda, FinalPlanChoice.AGREE);
        agendaOptionRepository.saveAll(
                List.of(agree, AgendaOption.finalPlan(agenda, FinalPlanChoice.REJECT)));
        // 최종 확정 안건을 만든 뒤에 끝낸다. D-DAY가 지나 안건을 못 열면 그 전에 예외가 나서 자유 안건은 그대로 남는다
        expireVotingCustomAgendas(me, roomId);

        // 1인 방이면 아래 판정에서 바로 FINALIZED가 되므로, 방을 먼저 REVIEWING으로 바꾼다
        room.startReview();
        // 열린 기록이 계획 확정 기록보다 먼저 남도록 판정 전에 남긴다
        agendaChangePublisher.opened(me, agenda);
        // 연 사람은 이 계획에 동의한 것으로 본다 (명세 C-01)
        voteRepository.save(Vote.create(agenda, agree, me, now));
        judge(room, me, agenda, now);

        return toDetail(agenda, me);
    }
}
