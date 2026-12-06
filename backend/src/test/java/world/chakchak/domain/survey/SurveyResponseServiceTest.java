package world.chakchak.domain.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;
import world.chakchak.domain.survey.dto.SubmitSurveyRequest;
import world.chakchak.domain.survey.dto.SubmitSurveyResponse;
import world.chakchak.domain.survey.dto.SurveyMeResponse;
import world.chakchak.domain.survey.entity.ActivityCode;
import world.chakchak.domain.survey.entity.SurveyResponse;
import world.chakchak.domain.survey.errorcode.SurveySubmitErrorCode;
import world.chakchak.domain.survey.repository.SurveyResponseRepository;
import world.chakchak.domain.survey.service.SurveyResponseService;
import world.chakchak.domain.user.entity.User;
import world.chakchak.global.error.BusinessException;

@ExtendWith(MockitoExtension.class)
class SurveyResponseServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2027, 6, 1, 12, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL);
    private static final Long ROOM_ID = 1L;
    private static final Long USER_ID = 2L;
    private static final Long MEMBER_ID = 3L;
    private static final SubmitSurveyRequest PLANNING_REQUEST =
            new SubmitSurveyRequest(null, null, null, List.of(ActivityCode.FOOD), "없음");

    @Mock private SurveyResponseRepository surveyResponseRepository;
    @Mock private RoomService roomService;
    @Mock private RoomMemberService roomMemberService;

    private SurveyResponseService surveyResponseService;
    private RoomMember member;

    @BeforeEach
    void setUp() {
        surveyResponseService =
                new SurveyResponseService(
                        surveyResponseRepository, CLOCK, roomService, roomMemberService);
        Room room =
                Room.create(
                        "여름 여행",
                        "부산",
                        LocalDate.of(2027, 7, 1),
                        LocalDate.of(2027, 7, 3),
                        "ABCD1234",
                        RoomStatus.PLANNING,
                        CLOCK);
        ReflectionTestUtils.setField(room, "id", ROOM_ID);
        member = RoomMember.create(room, User.create("a@chakchak.test", "가", "hash"), CLOCK);
        ReflectionTestUtils.setField(member, "id", MEMBER_ID);
    }

    private static DataIntegrityViolationException uniqueViolation(String constraintName) {
        return new DataIntegrityViolationException(
                "중복", new ConstraintViolationException("중복", new SQLException(), constraintName));
    }

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("계획 단계 설문은 활동 취향과 피하고 싶은 것만 저장한다")
            void planning() {
                given(surveyResponseRepository.saveAndFlush(any()))
                        .willAnswer(invocation -> invocation.getArgument(0));

                SubmitSurveyResponse result =
                        surveyResponseService.save(member, PLANNING_REQUEST, false);

                assertThat(result.submittedAt()).isEqualTo(NOW);
                assertThat(result.surveyClosed()).isFalse();
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("같은 멤버의 설문이 동시에 저장되면 이미 제출했다고 알린다")
            void duplicateMember() {
                given(surveyResponseRepository.saveAndFlush(any()))
                        .willThrow(uniqueViolation("UK_SURVEY_RESPONSE_ROOM_MEMBER"));

                assertThatThrownBy(
                                () -> surveyResponseService.save(member, PLANNING_REQUEST, false))
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(SurveySubmitErrorCode.ALREADY_SUBMITTED);
            }

            @Test
            @DisplayName("다른 제약 조건 위반은 그대로 던진다")
            void otherConstraint() {
                DataIntegrityViolationException exception =
                        uniqueViolation("fk_survey_response_member");
                given(surveyResponseRepository.saveAndFlush(any())).willThrow(exception);

                assertThatThrownBy(
                                () -> surveyResponseService.save(member, PLANNING_REQUEST, false))
                        .isSameAs(exception);
            }

            @Test
            @DisplayName("제약 조건 위반이 원인이 아니면 그대로 던진다")
            void notConstraintViolation() {
                DataIntegrityViolationException exception =
                        new DataIntegrityViolationException("데이터 오류", new IllegalStateException());
                given(surveyResponseRepository.saveAndFlush(any())).willThrow(exception);

                assertThatThrownBy(
                                () -> surveyResponseService.save(member, PLANNING_REQUEST, false))
                        .isSameAs(exception);
            }
        }
    }

    @Nested
    class Read {

        @Nested
        class Success {

            @Test
            @DisplayName("계획 단계에 낸 설문은 숙소와 이동 강도가 비어 있다")
            void planningResponse() {
                SurveyResponse response =
                        SurveyResponse.createForPlanning(
                                member, List.of(ActivityCode.FOOD), "없음", CLOCK);
                given(roomMemberService.getActiveMember(ROOM_ID, USER_ID)).willReturn(member);
                given(surveyResponseRepository.findByRoomMember_Id(MEMBER_ID))
                        .willReturn(Optional.of(response));

                SurveyMeResponse result = surveyResponseService.getMine(ROOM_ID, USER_ID);

                assertThat(result.budget()).isNull();
                assertThat(result.stayType()).isNull();
                assertThat(result.pace()).isNull();
                assertThat(result.actPrefs())
                        .containsExactly(
                                new SurveyMeResponse.Option("FOOD", ActivityCode.FOOD.getLabel()));
            }
        }
    }
}
