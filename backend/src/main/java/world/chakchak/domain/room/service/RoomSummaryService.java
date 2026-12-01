package world.chakchak.domain.room.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.changelog.entity.ChangeLog;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.repository.ChangeLogRepository;
import world.chakchak.domain.room.dto.SummaryResponse;
import world.chakchak.domain.room.dto.SummaryResponse.Kind;
import world.chakchak.domain.room.dto.SummaryResponse.SummaryGroup;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.errorcode.RoomErrorCode;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.survey.repository.SurveyResponseRepository;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RoomSummaryService {

    private static final int MAX_LINES = 5;

    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final SurveyResponseRepository surveyResponseRepository;
    private final ChangeLogRepository changeLogRepository;
    private final UnvotedAgendaProvider unvotedAgendaProvider;
    private final ActivePlaceFilterProvider activePlaceFilterProvider;
    private final Clock clock;

    public SummaryResponse getSummary(Long roomId, Long userId) {
        RoomRepository.RoomMemberAccessProjection access =
                roomRepository
                        .findRoomAndMemberForAccess(roomId, userId)
                        .orElseThrow(() -> new BusinessException(RoomErrorCode.ROOM_NOT_FOUND));
        RoomMember member = access.getActiveMember();
        if (member == null) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        LocalDateTime since =
                member.getLastSeenAt() == null ? member.getJoinedAt() : member.getLastSeenAt();
        LocalDateTime until = LocalDateTime.now(clock);
        List<ChangeLog> registrations =
                changeLogRepository.findPlaceRegistrationsAfterSeenExcludingActor(
                        roomId, member.getId(), since, EventKind.PLACE_REGISTERED);
        List<ChangeLogRepository.SummaryLineProjection> summaryLines =
                changeLogRepository.findSummaryLinesAfterSeenExcludingActor(
                        roomId, member.getId(), since);
        SummaryResult summary = summarize(summaryLines, registrations);
        // 설문은 조율 방에만 있다. 조율 방이 아닌 방의 멤버에게는 설문 제출을 할 일로 보여 주지 않는다
        boolean surveyNotSubmitted =
                access.getRoom().isCoordinated()
                        && surveyResponseRepository.findByRoomMember_Id(member.getId()).isEmpty();
        return new SummaryResponse(
                since,
                until,
                summary.totalChanges(),
                summary.groups(),
                new SummaryResponse.NeedsMyAction(
                        surveyNotSubmitted,
                        unvotedAgendaProvider.findUnvotedAgendas(roomId, member.getId())));
    }

    private SummaryResult summarize(
            List<ChangeLogRepository.SummaryLineProjection> summaryLines,
            List<ChangeLog> registrations) {
        Map<EventKind, SummaryGroupAccumulator> groups = new EnumMap<>(EventKind.class);
        long totalChanges = registrations.size();

        for (ChangeLogRepository.SummaryLineProjection summaryLine : summaryLines) {
            EventKind kind = EventKind.valueOf(summaryLine.getGroupKind());
            SummaryGroupAccumulator group = groups.get(kind);
            if (group == null) {
                group =
                        new SummaryGroupAccumulator(
                                kind, summaryLine.getChangeCount(), summaryLine.getFirstId());
                groups.put(kind, group);
                totalChanges += summaryLine.getChangeCount();
            }
            if (group.lines.size() < MAX_LINES) {
                group.lines.add(summaryLine.getLine());
            }
        }

        List<ChangeLog> validRegistrations =
                activePlaceFilterProvider.filterActivePlaces(registrations).stream()
                        .sorted(Comparator.comparing(ChangeLog::getId))
                        .toList();
        if (!validRegistrations.isEmpty()) {
            groups.put(
                    EventKind.PLACE_REGISTERED,
                    new SummaryGroupAccumulator(
                            EventKind.PLACE_REGISTERED,
                            (long) validRegistrations.size(),
                            validRegistrations.getFirst().getId(),
                            validRegistrations.stream()
                                    .limit(MAX_LINES)
                                    .map(ChangeLog::getSummary)
                                    .toList()));
        }

        List<SummaryGroup> summaries =
                groups.values().stream()
                        .sorted(Comparator.comparingLong(group -> group.firstId))
                        .map(group ->
                                new SummaryGroup(
                                        Kind.valueOf(group.kind.name()),
                                        group.count,
                                        List.copyOf(group.lines)))
                        .toList();
        return new SummaryResult(totalChanges, summaries);
    }

    private record SummaryResult(long totalChanges, List<SummaryGroup> groups) {}

    private static final class SummaryGroupAccumulator {
        private final EventKind kind;
        private final long count;
        private final long firstId;
        private final List<String> lines;

        private SummaryGroupAccumulator(EventKind kind, long count, long firstId) {
            this(kind, count, firstId, new ArrayList<>());
        }

        private SummaryGroupAccumulator(
                EventKind kind, long count, long firstId, List<String> lines) {
            this.kind = kind;
            this.count = count;
            this.firstId = firstId;
            this.lines = new ArrayList<>(lines);
        }
    }
}
