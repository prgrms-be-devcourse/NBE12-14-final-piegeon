package world.chakchak.domain.room;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.repository.RoomRepository;

@IntegrationTest
class RoomRepositoryTest {

    @Autowired private RoomRepository roomRepository;
    @Autowired private Clock clock;

    @Test
    @DisplayName("방을 저장한 뒤 ID로 조회하면 enum 문자열과 날짜가 유지된다")
    void savesAndFindsRoom() {
        Room saved =
                roomRepository.save(
                        Room.create(
                                "여름 여행",
                                "일본",
                                LocalDate.of(2027, 7, 1),
                                LocalDate.of(2027, 7, 3),
                                "ABCD1234",
                                RoomStatus.SURVEYING,
                                clock));

        Room found = roomRepository.findById(saved.getId()).orElseThrow();

        assertThat(found.getStatus()).isEqualTo(RoomStatus.SURVEYING);
        assertThat(found.getStartDate()).isEqualTo(LocalDate.of(2027, 7, 1));
        assertThat(found.getOpinionDeadlineAt()).isNotNull();
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(found.getModifiedAt()).isNotNull();
    }

    @Nested
    class Read {

        private Room saveRoom(LocalDate startDate, RoomStatus status) {
            return roomRepository.saveAndFlush(
                    Room.create(
                            "스케줄러 대상",
                            "부산",
                            startDate,
                            startDate.plusDays(1),
                            UUID.randomUUID().toString().substring(0, 8),
                            status,
                            clock));
        }

        private Room saveRoom(LocalDate startDate, RoomType type) {
            return roomRepository.saveAndFlush(
                    Room.create(
                            "스케줄러 대상",
                            "부산",
                            startDate,
                            startDate.plusDays(1),
                            UUID.randomUUID().toString().substring(0, 8),
                            type,
                            clock));
        }

        // 다른 테스트가 남긴 방이 섞일 수 있어 이 테스트에서 만든 방만 확인한다
        @Nested
        @Transactional
        class Success {

            @Test
            @DisplayName("의견 마감이 지났고 설문이 마감되지 않았으며 아직 D-DAY 전인 SURVEYING 방만 찾는다")
            void findsRoomsPastOpinionDeadline() {
                LocalDate farStart = LocalDate.now(clock).plusDays(30);
                Room overdue = saveRoom(farStart, RoomStatus.SURVEYING);
                Room closed = saveRoom(farStart, RoomStatus.SURVEYING);
                closed.closeSurveyIfReady(1, 1, closed.getOpinionDeadlineAt());
                roomRepository.flush();
                Room planning = saveRoom(farStart, RoomStatus.PLANNING);
                LocalDateTime now = overdue.getOpinionDeadlineAt().plusMinutes(1);
                LocalDate today = now.toLocalDate();
                Room atTally = saveRoom(today, RoomStatus.SURVEYING);

                List<Long> roomIds =
                        roomRepository.findRoomIdsPastOpinionDeadline(
                                RoomStatus.SURVEYING, now, today);

                assertThat(roomIds)
                        .contains(overdue.getId())
                        .doesNotContain(closed.getId(), planning.getId(), atTally.getId());
            }

            @Test
            @DisplayName("의견 기한이 없는 자유 방은 설문 마감 대상으로 찾지 않는다")
            void excludesFreeRoomFromOpinionDeadline() {
                Room free = saveRoom(LocalDate.now(clock).plusDays(30), RoomType.FREE);
                LocalDateTime now = LocalDateTime.now(clock).plusDays(10);

                List<Long> surveying =
                        roomRepository.findRoomIdsPastOpinionDeadline(
                                RoomStatus.SURVEYING, now, now.toLocalDate());
                List<Long> planning =
                        roomRepository.findRoomIdsPastOpinionDeadline(
                                RoomStatus.PLANNING, now, now.toLocalDate());

                assertThat(surveying).doesNotContain(free.getId());
                assertThat(planning).doesNotContain(free.getId());
            }

            @Test
            @DisplayName("설문 응답이 없어도 의견 기한이 없는 자유 방은 정리 대상으로 찾지 않고, 여행이 끝난 뒤에만 찾는다")
            void selectsFreeRoomForCleanupOnlyAfterTrip() {
                LocalDate start = LocalDate.now(clock).plusDays(30);
                Room free = saveRoom(start, RoomType.FREE);
                Room coordinated = saveRoom(start, RoomStatus.EXPIRED);
                LocalDateTime farFuture = LocalDateTime.now(clock).plusYears(1);

                List<Long> beforeTripEnds =
                        roomRepository.findRoomIdsExpiredForCleanup(farFuture, start);
                List<Long> afterTripEnds =
                        roomRepository.findRoomIdsExpiredForCleanup(farFuture, start.plusDays(2));

                assertThat(beforeTripEnds)
                        .contains(coordinated.getId())
                        .doesNotContain(free.getId());
                assertThat(afterTripEnds).contains(free.getId());
            }

            @Test
            @DisplayName("의견 마감 전인 방은 찾지 않는다")
            void excludesRoomsBeforeOpinionDeadline() {
                Room room = saveRoom(LocalDate.now(clock).plusDays(30), RoomStatus.SURVEYING);
                LocalDateTime now = room.getOpinionDeadlineAt().minusSeconds(1);

                List<Long> roomIds =
                        roomRepository.findRoomIdsPastOpinionDeadline(
                                RoomStatus.SURVEYING, now, now.toLocalDate());

                assertThat(roomIds).doesNotContain(room.getId());
            }

            @Test
            @DisplayName("D-DAY가 된 조율 방 중 아직 확정되지 않은 방만 찾고 자유 방은 뺀다")
            void findsRoomsAtFinalTally() {
                LocalDate today = LocalDate.now(clock);
                Room surveying = saveRoom(today, RoomStatus.SURVEYING);
                Room reviewing = saveRoom(today, RoomStatus.REVIEWING);
                Room planning = saveRoom(today, RoomStatus.PLANNING);
                Room finalized = saveRoom(today, RoomStatus.FINALIZED);
                Room notYet = saveRoom(today.plusDays(1), RoomStatus.SURVEYING);
                Room free = saveRoom(today, RoomType.FREE);

                List<Long> roomIds =
                        roomRepository.findRoomIdsAtFinalTally(
                                RoomType.COORDINATED,
                                List.of(
                                        RoomStatus.SURVEYING,
                                        RoomStatus.PLANNING,
                                        RoomStatus.REVIEWING),
                                today);

                assertThat(roomIds)
                        .contains(surveying.getId(), reviewing.getId(), planning.getId())
                        .doesNotContain(finalized.getId(), notYet.getId(), free.getId());
            }

            @Test
            @DisplayName("방 종류와 상태별 개수를 한 번에 집계한다")
            void countsRoomsByTypeAndStatus() {
                LocalDate start = LocalDate.now(clock).plusDays(30);
                long beforeCoordinatedSurveying =
                        countOf(RoomType.COORDINATED, RoomStatus.SURVEYING);
                long beforeFreePlanning = countOf(RoomType.FREE, RoomStatus.PLANNING);

                saveRoom(start, RoomStatus.SURVEYING);
                saveRoom(start, RoomStatus.SURVEYING);
                saveRoom(start, RoomType.FREE);

                assertThat(countOf(RoomType.COORDINATED, RoomStatus.SURVEYING))
                        .isEqualTo(beforeCoordinatedSurveying + 2);
                assertThat(countOf(RoomType.FREE, RoomStatus.PLANNING))
                        .isEqualTo(beforeFreePlanning + 1);
            }

            private long countOf(RoomType type, RoomStatus status) {
                return roomRepository.countByRoomTypeAndStatus().stream()
                        .filter(r -> r.getRoomType() == type && r.getStatus() == status)
                        .mapToLong(RoomRepository.RoomTypeStatusCountProjection::getCount)
                        .findFirst()
                        .orElse(0L);
            }
        }
    }
}
