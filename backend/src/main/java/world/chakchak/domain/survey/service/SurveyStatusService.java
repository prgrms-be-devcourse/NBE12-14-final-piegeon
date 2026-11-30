package world.chakchak.domain.survey.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.room.errorcode.RoomErrorCode;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.survey.dto.SurveyStatusResponse;
import world.chakchak.global.error.BusinessException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SurveyStatusService {

    private final RoomMemberService roomMemberService;

    public SurveyStatusResponse getStatus(Long roomId, Long userId) {
        var member = roomMemberService.getActiveMember(roomId, userId);
        var room = member.getRoom();
        // 설문은 조율 방에만 있다. 자유 방에서 부르면 진행 중인 설문이 있는 것처럼 보이지 않게 막는다
        if (!room.isCoordinated()) {
            throw new BusinessException(RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
        }
        List<RoomMemberRepository.ActiveRoomMemberSummary> summaries =
                roomMemberService.getActiveMemberSummaries(roomId);
        boolean closed = room.getSurveyClosedAt() != null;
        List<SurveyStatusResponse.MemberStatus> members =
                summaries.stream()
                        .map(summary ->
                                new SurveyStatusResponse.MemberStatus(
                                        summary.getMemberId(),
                                        summary.getName(),
                                        summary.getSurveySubmitted(),
                                        summary.getSurveySubmitted()
                                                ? summary.getSubmittedAt()
                                                : null))
                        .toList();
        long submittedCount =
                summaries.stream()
                        .filter(RoomMemberRepository.ActiveRoomMemberSummary::getSurveySubmitted)
                        .count();
        return new SurveyStatusResponse(
                closed, room.getOpinionDeadlineAt(), members.size(), submittedCount, members);
    }
}
