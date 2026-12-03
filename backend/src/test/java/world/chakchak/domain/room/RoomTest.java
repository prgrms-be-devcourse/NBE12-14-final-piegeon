package world.chakchak.domain.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;

class RoomTest {

    @Test
    @DisplayName("방은 전달받은 기본 정보와 상태를 보유한다")
    void createsRoom() {
        Room room =
                Room.create(
                        "여름 여행",
                        "일본",
                        LocalDate.of(2027, 7, 1),
                        LocalDate.of(2027, 7, 3),
                        "ABCD1234",
                        RoomStatus.SURVEYING,
                        Clock.fixed(
                                LocalDateTime.of(2027, 1, 1, 12, 0)
                                        .atZone(ZoneId.of("Asia/Seoul"))
                                        .toInstant(),
                                ZoneId.of("Asia/Seoul")));

        assertThat(room.getName()).isEqualTo("여름 여행");
        assertThat(room.getDestination()).isEqualTo("일본");
        assertThat(room.getStartDate()).isEqualTo(LocalDate.of(2027, 7, 1));
        assertThat(room.getEndDate()).isEqualTo(LocalDate.of(2027, 7, 3));
        assertThat(room.getInviteCode()).isEqualTo("ABCD1234");
        assertThat(room.getStatus()).isEqualTo(RoomStatus.SURVEYING);
        assertThat(room.getOpinionDeadlineAt()).isEqualTo(LocalDateTime.of(2027, 1, 4, 12, 0));
        assertThat(room.getSurveyClosedAt()).isNull();
        assertThat(room.getFinalizedAt()).isNull();
    }

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2027, 6, 1, 12, 0);

    private static Room roomIn(RoomStatus status) {
        return Room.create(
                "여름 여행",
                "부산",
                LocalDate.of(2027, 7, 1),
                LocalDate.of(2027, 7, 3),
                "ABCD1234",
                status,
                Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL));
    }

    private static Room roomOf(RoomType type) {
        return Room.create(
                "여름 여행",
                "부산",
                LocalDate.of(2027, 7, 1),
                LocalDate.of(2027, 7, 3),
                "ABCD1234",
                type,
                Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL));
    }

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("방을 만들면 최대 정원은 10명으로 설정된다")
            void defaultsCapacityToTen() {
                Room room = roomOf(RoomType.COORDINATED);

                assertThat(room.getMaxCapacity()).isEqualTo(10);
            }

            @Test
            @DisplayName("조율 방은 SURVEYING으로 시작하고 의견 기한은 생성 시각 + 3일이다")
            void startsCoordinatedRoomInSurveying() {
                Room room = roomOf(RoomType.COORDINATED);

                assertThat(room.getRoomType()).isEqualTo(RoomType.COORDINATED);
                assertThat(room.isCoordinated()).isTrue();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.SURVEYING);
                assertThat(room.getOpinionDeadlineAt()).isEqualTo(NOW.plusDays(3));
            }

            @Test
            @DisplayName("출발 1일 전에 만든 조율 방의 의견 기한은 출발일 0시로 제한된다")
            void limitsDeadlineToStartOfDayWhenDepartureIsTomorrow() {
                LocalDate startDate = NOW.toLocalDate().plusDays(1);
                Room room =
                        Room.create(
                                "여름 여행",
                                "부산",
                                startDate,
                                startDate.plusDays(2),
                                "ABCD1234",
                                RoomType.COORDINATED,
                                Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL));

                assertThat(room.getOpinionDeadlineAt()).isEqualTo(startDate.atStartOfDay());
            }

            @Test
            @DisplayName("출발 2일 전에 만든 조율 방의 의견 기한은 출발일 0시로 제한된다")
            void limitsDeadlineToStartOfDayWhenDepartureIsInTwoDays() {
                LocalDate startDate = NOW.toLocalDate().plusDays(2);
                Room room =
                        Room.create(
                                "여름 여행",
                                "부산",
                                startDate,
                                startDate.plusDays(2),
                                "ABCD1234",
                                RoomType.COORDINATED,
                                Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL));

                assertThat(room.getOpinionDeadlineAt()).isEqualTo(startDate.atStartOfDay());
            }

            @Test
            @DisplayName("자유 방은 설문 없이 PLANNING으로 시작하고 의견 기한이 없다")
            void startsFreeRoomInPlanningWithoutDeadline() {
                Room room = roomOf(RoomType.FREE);

                assertThat(room.getRoomType()).isEqualTo(RoomType.FREE);
                assertThat(room.isCoordinated()).isFalse();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.PLANNING);
                assertThat(room.getOpinionDeadlineAt()).isNull();
                assertThat(room.getSurveyClosedAt()).isNull();
            }

            @Test
            @DisplayName("방 종류 없이(null) 만들면 조율 방이 아닌 방으로 잘못 만들지 않고 바로 실패한다")
            void requiresRoomType() {
                assertThatThrownBy(() -> roomOf(null)).isInstanceOf(NullPointerException.class);
            }

            @Test
            @DisplayName("상태를 직접 정해 만든 방은 조율 방이다")
            void treatsRoomCreatedWithStatusAsCoordinated() {
                Room room = roomIn(RoomStatus.PLANNING);

                assertThat(room.getRoomType()).isEqualTo(RoomType.COORDINATED);
            }
        }
    }

    @Nested
    class Read {

        @Nested
        class Success {

            @Test
            @DisplayName("합류할 때 설문은 조율 방이면서 최종 확정 전일 때만 요구한다")
            void requiresSurveyOnlyForCoordinatedRoomBeforeFinalized() {
                Room surveying = roomIn(RoomStatus.SURVEYING);
                Room finalized = roomIn(RoomStatus.FINALIZED);
                Room free = roomOf(RoomType.FREE);

                assertThat(surveying.isSurveyRequiredOnJoin()).isTrue();
                assertThat(finalized.isSurveyRequiredOnJoin()).isFalse();
                assertThat(free.isSurveyRequiredOnJoin()).isFalse();
            }

            @Test
            @DisplayName("의견 기한이 없는 자유 방은 설문 마감 판정에서 아무것도 바꾸지 않는다")
            void ignoresSurveyCloseForFreeRoom() {
                Room room = roomOf(RoomType.FREE);

                boolean closed = room.closeSurveyIfReady(1, 0, NOW.plusYears(1));

                assertThat(closed).isFalse();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.PLANNING);
            }

            @Test
            @DisplayName("의견 기한 없이 SURVEYING인 방(잘못 보정된 데이터)도 NPE 없이 마감 아님으로 본다")
            void treatsMissingDeadlineAsNotPassed() {
                Room room = roomOf(RoomType.FREE);
                ReflectionTestUtils.setField(room, "status", RoomStatus.SURVEYING);

                boolean closed = room.closeSurveyIfReady(2, 0, NOW.plusYears(1));

                assertThat(closed).isFalse();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.SURVEYING);
            }
        }
    }

    @Nested
    class Update {

        @Nested
        class Success {

            @Test
            @DisplayName("설문 조율이 끝나면 SURVEYING에서 PLANNING으로 넘어간다")
            void startsPlanning() {
                Room room = roomIn(RoomStatus.SURVEYING);

                room.startPlanning();

                assertThat(room.getStatus()).isEqualTo(RoomStatus.PLANNING);
            }

            @Test
            @DisplayName("최종 확정 투표를 열면 PLANNING에서 REVIEWING으로 넘어간다")
            void startsReview() {
                Room room = roomIn(RoomStatus.PLANNING);

                room.startReview();

                assertThat(room.getStatus()).isEqualTo(RoomStatus.REVIEWING);
            }

            @Test
            @DisplayName("최종 확정에 동의로 결정되면 FINALIZED가 되고 확정 시각이 기록된다")
            void finalizesPlan() {
                Room room = roomIn(RoomStatus.REVIEWING);

                room.finalizePlan(NOW);

                assertThat(room.getStatus()).isEqualTo(RoomStatus.FINALIZED);
                assertThat(room.getFinalizedAt()).isEqualTo(NOW);
            }

            @Test
            @DisplayName("최종 확정 투표가 반대나 미결로 끝나면 PLANNING으로 돌아간다")
            void returnsToPlanning() {
                Room room = roomIn(RoomStatus.REVIEWING);

                room.returnToPlanning();

                assertThat(room.getStatus()).isEqualTo(RoomStatus.PLANNING);
                assertThat(room.getFinalizedAt()).isNull();
            }

            @Test
            @DisplayName("의견 마감 시각이 지났는데 제출이 0건이면 설문을 마감하지 않고 방이 EXPIRED가 된다")
            void expiresWhenDeadlinePassedWithoutResponses() {
                Room room = roomIn(RoomStatus.SURVEYING);

                boolean closed = room.closeSurveyIfReady(1, 0, room.getOpinionDeadlineAt());

                assertThat(closed).isFalse();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.EXPIRED);
                assertThat(room.getSurveyClosedAt()).isNull();
            }

            @Test
            @DisplayName("의견 마감 시각이 지났고 제출이 1건 이상이면 미제출자가 있어도 설문이 마감된다")
            void closesWhenDeadlinePassedWithResponses() {
                Room room = roomIn(RoomStatus.SURVEYING);
                LocalDateTime deadline = room.getOpinionDeadlineAt();

                boolean closed = room.closeSurveyIfReady(2, 1, deadline);

                assertThat(closed).isTrue();
                assertThat(room.getStatus()).isEqualTo(RoomStatus.SURVEYING);
                assertThat(room.getSurveyClosedAt()).isEqualTo(deadline);
            }

            @Test
            @DisplayName("D-DAY까지 설문 조율을 끝내지 못한 SURVEYING 방은 EXPIRED가 된다")
            void expiresSurveyingRoom() {
                Room room = roomIn(RoomStatus.SURVEYING);

                room.expire();

                assertThat(room.getStatus()).isEqualTo(RoomStatus.EXPIRED);
            }

            @Test
            @DisplayName("D-DAY까지 최종 확정하지 못한 PLANNING 조율 방은 EXPIRED가 된다")
            void expiresPlanningRoom() {
                Room room = roomIn(RoomStatus.PLANNING);

                room.expire();

                assertThat(room.getStatus()).isEqualTo(RoomStatus.EXPIRED);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("SURVEYING이 아닌 방은 PLANNING으로 넘길 수 없다")
            void rejectsStartPlanningOutsideSurveying() {
                Room room = roomIn(RoomStatus.PLANNING);

                assertThatThrownBy(room::startPlanning).isInstanceOf(IllegalStateException.class);
            }

            @Test
            @DisplayName("PLANNING이 아닌 방은 최종 확정 투표를 열 수 없다")
            void rejectsStartReviewOutsidePlanning() {
                Room room = roomIn(RoomStatus.REVIEWING);

                assertThatThrownBy(room::startReview).isInstanceOf(IllegalStateException.class);
            }

            @Test
            @DisplayName("REVIEWING이 아닌 방은 최종 확정할 수 없다")
            void rejectsFinalizeOutsideReviewing() {
                Room room = roomIn(RoomStatus.PLANNING);

                assertThatThrownBy(() -> room.finalizePlan(NOW))
                        .isInstanceOf(IllegalStateException.class);
                assertThat(room.getFinalizedAt()).isNull();
            }

            @Test
            @DisplayName("REVIEWING이 아닌 방은 PLANNING으로 되돌릴 수 없다")
            void rejectsReturnOutsideReviewing() {
                Room room = roomIn(RoomStatus.FINALIZED);

                assertThatThrownBy(room::returnToPlanning)
                        .isInstanceOf(IllegalStateException.class);
            }

            @Test
            @DisplayName("SURVEYING·PLANNING이 아닌 방은 EXPIRED로 바꿀 수 없다")
            void rejectsExpireOutsideSurveyingOrPlanning() {
                Room room = roomIn(RoomStatus.REVIEWING);

                assertThatThrownBy(room::expire).isInstanceOf(IllegalStateException.class);
                assertThat(room.getStatus()).isEqualTo(RoomStatus.REVIEWING);
            }

            @Test
            @DisplayName("자유 방은 확정 단계가 없어 EXPIRED로 바꿀 수 없다")
            void rejectsExpireFreeRoom() {
                Room room = roomOf(RoomType.FREE);

                assertThatThrownBy(room::expire).isInstanceOf(IllegalStateException.class);
                assertThat(room.getStatus()).isEqualTo(RoomStatus.PLANNING);
            }
        }
    }
}
