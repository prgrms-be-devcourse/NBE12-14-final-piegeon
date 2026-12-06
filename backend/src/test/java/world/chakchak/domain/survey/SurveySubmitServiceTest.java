package world.chakchak.domain.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import world.chakchak.domain.agenda.service.AgendaService;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.errorcode.RoomErrorCode;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;
import world.chakchak.domain.survey.dto.SubmitSurveyRequest;
import world.chakchak.domain.survey.dto.SubmitSurveyResponse;
import world.chakchak.domain.survey.entity.ActivityCode;
import world.chakchak.domain.survey.entity.Pace;
import world.chakchak.domain.survey.entity.StayType;
import world.chakchak.domain.survey.errorcode.SurveySubmitErrorCode;
import world.chakchak.domain.survey.service.SurveyResponseService;
import world.chakchak.domain.survey.service.SurveySubmitService;
import world.chakchak.domain.user.entity.User;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;
import world.chakchak.global.error.ErrorCode;

@ExtendWith(MockitoExtension.class)
class SurveySubmitServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // 방을 만든 시각. 의견 마감은 3일 뒤인 2027-06-04 12:00이다
    private static final LocalDateTime CREATED = LocalDateTime.of(2027, 6, 1, 12, 0);
    private static final LocalDateTime BEFORE_DEADLINE = LocalDateTime.of(2027, 6, 2, 12, 0);
    private static final LocalDateTime AFTER_DEADLINE = LocalDateTime.of(2027, 6, 5, 12, 0);
    private static final Long ROOM_ID = 1L;
    private static final Long USER_ID = 2L;
    private static final Long MEMBER_ID = 3L;

    @Mock private RoomService roomService;
    @Mock private RoomMemberService roomMemberService;
    @Mock private SurveyResponseService surveyResponseService;
    @Mock private AgendaService agendaService;
    @Mock private ApplicationEventPublisher eventPublisher;

    private Room room;
    private RoomMember member;

    @BeforeEach
    void setUp() {
        room = coordinatedRoom(RoomStatus.SURVEYING);
    }

    private static Clock clockAt(LocalDateTime now) {
        return Clock.fixed(now.atZone(SEOUL).toInstant(), SEOUL);
    }

    private static Room coordinatedRoom(RoomStatus status) {
        Room room =
                Room.create(
                        "여름 여행",
                        "부산",
                        LocalDate.of(2027, 7, 1),
                        LocalDate.of(2027, 7, 3),
                        "ABCD1234",
                        status,
                        clockAt(CREATED));
        ReflectionTestUtils.setField(room, "id", ROOM_ID);
        return room;
    }

    private SurveySubmitService serviceAt(LocalDateTime now) {
        return new SurveySubmitService(
                roomService,
                roomMemberService,
                surveyResponseService,
                agendaService,
                eventPublisher,
                clockAt(now));
    }

    private void givenRoom(Room target) {
        room = target;
        member =
                RoomMember.create(
                        room, User.create("a@chakchak.test", "가", "hash"), clockAt(CREATED));
        ReflectionTestUtils.setField(member, "id", MEMBER_ID);
        given(roomService.getForUpdate(ROOM_ID)).willReturn(room);
        given(roomMemberService.getActiveMember(ROOM_ID, USER_ID)).willReturn(member);
    }

    private void givenSavedAt(LocalDateTime submittedAt) {
        given(surveyResponseService.save(any(), any(), anyBoolean()))
                .willReturn(new SubmitSurveyResponse(10L, submittedAt, false));
    }

    private void givenCounts(long members, long responses) {
        given(roomMemberService.countActiveMembers(ROOM_ID)).willReturn(members);
        given(surveyResponseService.countActiveResponses(ROOM_ID)).willReturn(responses);
    }

    private static SubmitSurveyRequest surveyingRequest() {
        return new SubmitSurveyRequest(
                500_000L, StayType.HOTEL, Pace.NORMAL, List.of(ActivityCode.FOOD), "없음");
    }

    private static SubmitSurveyRequest planningRequest() {
        return new SubmitSurveyRequest(null, null, null, List.of(ActivityCode.FOOD), "없음");
    }

    private static void assertError(Runnable call, ErrorCode errorCode) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    @Nested
    class Create {

        @Nested
        class Failure {

            @Test
            @DisplayName("자유 방에서는 설문을 낼 수 없다")
            void freeRoom() {
                Room free =
                        Room.create(
                                "자유 여행",
                                "제주",
                                LocalDate.of(2027, 7, 1),
                                LocalDate.of(2027, 7, 3),
                                "FREE1234",
                                RoomType.FREE,
                                clockAt(CREATED));
                givenRoom(free);

                assertError(
                        () ->
                                serviceAt(BEFORE_DEADLINE)
                                        .submit(ROOM_ID, USER_ID, planningRequest()),
                        RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
            }

            @ParameterizedTest
            @EnumSource(
                    value = RoomStatus.class,
                    names = {"FINALIZED", "EXPIRED"})
            @DisplayName("확정되거나 만료된 방에서는 설문을 낼 수 없다")
            void closedRoom(RoomStatus status) {
                givenRoom(coordinatedRoom(status));

                assertError(
                        () ->
                                serviceAt(BEFORE_DEADLINE)
                                        .submit(ROOM_ID, USER_ID, planningRequest()),
                        CommonErrorCode.INVALID_STATUS);
            }

            @Test
            @DisplayName("이미 설문을 냈으면 다시 낼 수 없다")
            void alreadySubmitted() {
                givenRoom(room);
                given(surveyResponseService.hasResponse(MEMBER_ID)).willReturn(true);

                assertError(
                        () ->
                                serviceAt(BEFORE_DEADLINE)
                                        .submit(ROOM_ID, USER_ID, surveyingRequest()),
                        SurveySubmitErrorCode.ALREADY_SUBMITTED);
            }

            static Stream<SubmitSurveyRequest> surveyingRequestsMissingItem() {
                List<ActivityCode> acts = List.of(ActivityCode.FOOD);
                return Stream.of(
                        new SubmitSurveyRequest(null, StayType.HOTEL, Pace.NORMAL, acts, "없음"),
                        new SubmitSurveyRequest(500_000L, null, Pace.NORMAL, acts, "없음"),
                        new SubmitSurveyRequest(500_000L, StayType.HOTEL, null, acts, "없음"));
            }

            @ParameterizedTest
            @MethodSource("surveyingRequestsMissingItem")
            @DisplayName("조율 중인 방에서는 예산·숙소·이동 강도를 모두 내야 한다")
            void surveyingMissingItem(SubmitSurveyRequest request) {
                givenRoom(room);

                assertError(
                        () -> serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, request),
                        CommonErrorCode.INVALID_INPUT);
            }

            static Stream<List<ActivityCode>> invalidActPrefs() {
                return Stream.of(
                        List.of(
                                ActivityCode.FOOD,
                                ActivityCode.NATURE,
                                ActivityCode.ACTIVITY,
                                ActivityCode.SHOPPING),
                        List.of(ActivityCode.FOOD, ActivityCode.FOOD));
            }

            @ParameterizedTest
            @MethodSource("invalidActPrefs")
            @DisplayName("활동 취향은 겹치지 않게 3개까지 고른다")
            void invalidActivityCount(List<ActivityCode> actPrefs) {
                givenRoom(room);
                SubmitSurveyRequest request =
                        new SubmitSurveyRequest(
                                500_000L, StayType.HOTEL, Pace.NORMAL, actPrefs, "없음");

                assertError(
                        () -> serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, request),
                        SurveySubmitErrorCode.INVALID_ACTIVITY_COUNT);
            }

            static Stream<SubmitSurveyRequest> planningRequestsWithItem() {
                List<ActivityCode> acts = List.of(ActivityCode.FOOD);
                return Stream.of(
                        new SubmitSurveyRequest(500_000L, null, null, acts, "없음"),
                        new SubmitSurveyRequest(null, StayType.HOTEL, null, acts, "없음"),
                        new SubmitSurveyRequest(null, null, Pace.NORMAL, acts, "없음"));
            }

            @ParameterizedTest
            @MethodSource("planningRequestsWithItem")
            @DisplayName("계획 단계에서는 예산·숙소·이동 강도를 받지 않는다")
            void planningWithSurveyingItem(SubmitSurveyRequest request) {
                givenRoom(coordinatedRoom(RoomStatus.PLANNING));

                assertError(
                        () -> serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, request),
                        CommonErrorCode.INVALID_INPUT);
            }

            @Test
            @DisplayName("의견 마감 뒤 첫 제출인데 낸 사람이 없으면 방이 만료되고 제출을 막는다")
            void expiresWhenNoResponseAfterDeadline() {
                givenRoom(room);
                givenCounts(2, 0);

                assertError(
                        () ->
                                serviceAt(AFTER_DEADLINE)
                                        .submit(ROOM_ID, USER_ID, surveyingRequest()),
                        CommonErrorCode.INVALID_STATUS);
                assertThat(room.getStatus()).isEqualTo(RoomStatus.EXPIRED);
                verify(surveyResponseService, never()).save(any(), any(), anyBoolean());
            }
        }

        @Nested
        class Success {

            @Test
            @DisplayName("계획 단계에서는 활동 취향만 저장하고 설문 마감을 확인하지 않는다")
            void planning() {
                givenRoom(coordinatedRoom(RoomStatus.PLANNING));
                givenSavedAt(BEFORE_DEADLINE);

                SubmitSurveyResponse result =
                        serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, planningRequest());

                assertThat(result.surveyClosed()).isFalse();
                verify(surveyResponseService).save(eq(member), any(), eq(false));
                verify(roomMemberService, never()).countActiveMembers(ROOM_ID);
            }

            @Test
            @DisplayName("마감 전에 아직 안 낸 멤버가 있으면 설문을 마감하지 않는다")
            void notAllSubmitted() {
                givenRoom(room);
                givenSavedAt(BEFORE_DEADLINE.minusMinutes(1));
                givenCounts(2, 1);

                SubmitSurveyResponse result =
                        serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, surveyingRequest());

                assertThat(result.surveyClosed()).isFalse();
                assertThat(room.getSurveyClosedAt()).isNull();
                verify(agendaService, never()).openSurveyAgendas(any(), any());
            }

            @Test
            @DisplayName("마지막 멤버가 내면 제출 시각으로 설문을 마감하고 안건을 연다")
            void lastMemberClosesSurvey() {
                LocalDateTime submittedAt = BEFORE_DEADLINE.plusSeconds(1);
                givenRoom(room);
                givenSavedAt(submittedAt);
                givenCounts(2, 2);

                SubmitSurveyResponse result =
                        serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, surveyingRequest());

                assertThat(result.surveyClosed()).isTrue();
                assertThat(room.getSurveyClosedAt()).isEqualTo(submittedAt);
                verify(agendaService).openSurveyAgendas(room, submittedAt);
            }

            @Test
            @DisplayName("이미 마감된 설문에 늦게 내면 저장만 한다")
            void alreadyClosedBeforeDeadline() {
                ReflectionTestUtils.setField(room, "surveyClosedAt", CREATED.plusDays(1));
                givenRoom(room);
                givenSavedAt(BEFORE_DEADLINE);

                SubmitSurveyResponse result =
                        serviceAt(BEFORE_DEADLINE).submit(ROOM_ID, USER_ID, surveyingRequest());

                assertThat(result.surveyClosed()).isFalse();
                verify(roomMemberService, never()).countActiveMembers(ROOM_ID);
            }

            @Test
            @DisplayName("의견 기한이 없는 방은 마감 전으로 보고 전원 제출만 확인한다")
            void noOpinionDeadline() {
                ReflectionTestUtils.setField(room, "opinionDeadlineAt", null);
                givenRoom(room);
                givenSavedAt(AFTER_DEADLINE);
                givenCounts(2, 1);

                SubmitSurveyResponse result =
                        serviceAt(AFTER_DEADLINE).submit(ROOM_ID, USER_ID, surveyingRequest());

                assertThat(result.surveyClosed()).isFalse();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.SURVEYING);
            }

            @Test
            @DisplayName("의견 마감 뒤 첫 제출이면 저장 전에 설문을 마감하고 안건을 연다")
            void closesBeforeSaveAfterDeadline() {
                givenRoom(room);
                givenSavedAt(AFTER_DEADLINE);
                givenCounts(2, 1);

                SubmitSurveyResponse result =
                        serviceAt(AFTER_DEADLINE).submit(ROOM_ID, USER_ID, surveyingRequest());

                assertThat(result.surveyClosed()).isTrue();
                assertThat(room.getSurveyClosedAt()).isEqualTo(AFTER_DEADLINE);
                verify(agendaService).openSurveyAgendas(room, AFTER_DEADLINE);
            }

            @Test
            @DisplayName("의견 마감 뒤라도 이미 마감된 설문이면 저장만 한다")
            void alreadyClosedAfterDeadline() {
                ReflectionTestUtils.setField(room, "surveyClosedAt", CREATED.plusDays(1));
                givenRoom(room);
                givenSavedAt(AFTER_DEADLINE);

                SubmitSurveyResponse result =
                        serviceAt(AFTER_DEADLINE).submit(ROOM_ID, USER_ID, surveyingRequest());

                assertThat(result.surveyClosed()).isFalse();
                verify(agendaService, never()).openSurveyAgendas(any(), any());
            }
        }
    }
}
