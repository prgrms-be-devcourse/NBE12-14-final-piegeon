package world.chakchak.domain.survey.event;

/**
 * SSE {@code survey.submitted}의 data. 설문 제출(S-02) 뒤 누가 제출했는지와 현재 제출 현황을 알린다.
 *
 * <p>설문이 아직 마감되지 않아 {@code SURVEY_CLOSED} 활동 기록이 남지 않을 때도 다른 멤버 화면의 제출 현황을 바로 갱신하려고 보낸다.
 */
public record SurveySubmittedEvent(Long memberId, long submittedCount, long totalMemberCount) {}
