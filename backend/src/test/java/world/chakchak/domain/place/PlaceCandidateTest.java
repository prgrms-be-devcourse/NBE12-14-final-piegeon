package world.chakchak.domain.place;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.user.entity.User;

/** PlaceCandidate 엔티티 규칙 단위 테스트. Spring 없이 돈다. */
class PlaceCandidateTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 12, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(SEOUL).toInstant(), SEOUL);

    private final Room room =
            Room.create(
                    "여름 여행",
                    "부산",
                    LocalDate.of(2027, 7, 1),
                    LocalDate.of(2027, 7, 3),
                    "ABCD1234",
                    RoomStatus.SURVEYING,
                    CLOCK);
    private final RoomMember member =
            RoomMember.create(
                    room, User.create("tester@example.com", "테스터", "hashed-password"), CLOCK);

    private PlaceCandidate newCandidate() {
        return PlaceCandidate.create(
                room,
                "place-1",
                "광장시장",
                "market",
                "서울특별시 종로구 창경궁로 88",
                "https://maps.google.com/?cid=1",
                "places/place-1/photos/p1",
                member);
    }

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("장소 후보는 전달받은 방과 Google 장소 정보를 보유하고 처음에는 미확정이다")
            void createsCandidate() {
                PlaceCandidate candidate = newCandidate();

                assertThat(candidate.getRoom()).isSameAs(room);
                assertThat(candidate.getGooglePlaceId()).isEqualTo("place-1");
                assertThat(candidate.getName()).isEqualTo("광장시장");
                assertThat(candidate.getPlaceType()).isEqualTo("market");
                assertThat(candidate.getAddress()).isEqualTo("서울특별시 종로구 창경궁로 88");
                assertThat(candidate.getGoogleMapsUrl())
                        .isEqualTo("https://maps.google.com/?cid=1");
                assertThat(candidate.getPhotoName()).isEqualTo("places/place-1/photos/p1");
                assertThat(candidate.getSuggestedBy()).isSameAs(member);
                assertThat(candidate.getConfirmedAt()).isNull();
                assertThat(candidate.isConfirmed()).isFalse();
            }
        }
    }

    @Nested
    class Update {

        @Nested
        class Success {

            @Test
            @DisplayName("장소 후보를 확정하면 확정 시각이 현재 시각으로 채워진다")
            void confirmsCandidate() {
                PlaceCandidate candidate = newCandidate();

                candidate.confirm(CLOCK);

                assertThat(candidate.getConfirmedAt()).isEqualTo(NOW);
                assertThat(candidate.isConfirmed()).isTrue();
            }

            @Test
            @DisplayName("이미 확정된 장소 후보를 다시 확정해도 에러 없이 끝나고 확정 시각은 처음 값 그대로다")
            void confirmIsIdempotent() {
                PlaceCandidate candidate = newCandidate();
                candidate.confirm(CLOCK);
                Clock later = Clock.offset(CLOCK, Duration.ofHours(1));

                candidate.confirm(later);

                assertThat(candidate.getConfirmedAt()).isEqualTo(NOW);
                assertThat(candidate.isConfirmed()).isTrue();
            }

            @Test
            @DisplayName("미응답 처리를 완료하면 처리 시각이 기록되고 다시 호출해도 처음 시각이 유지된다")
            void markDeadlineProcessedIsIdempotent() {
                PlaceCandidate candidate = newCandidate();
                LocalDateTime first = NOW.plusHours(1);
                LocalDateTime second = NOW.plusHours(2);

                candidate.markDeadlineProcessed(first);
                candidate.markDeadlineProcessed(second);

                assertThat(candidate.isDeadlineProcessed()).isTrue();
                assertThat(candidate.getDeadlineProcessedAt()).isEqualTo(first);
            }
        }
    }

    @Nested
    class CalculateVotingDeadline {

        private final LocalDateTime departureStart = LocalDateTime.of(2027, 7, 1, 0, 0);

        @Nested
        class Success {

            @Test
            @DisplayName("출발까지 30일 남으면 1/3인 10일이 최대치 7일로 제한된다")
            void capsAtSevenDaysForThirtyDaysRemaining() {
                LocalDateTime now = departureStart.minusDays(30);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(now.plusDays(7));
            }

            @Test
            @DisplayName("출발까지 7일 남으면 1/3인 2일 8시간 뒤가 투표 기한이다")
            void calculatesOneThirdForSevenDaysRemaining() {
                LocalDateTime now = departureStart.minusDays(7);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(now.plusDays(2).plusHours(8));
            }

            @Test
            @DisplayName("출발까지 3일 남으면 1/3인 24시간 뒤가 투표 기한이다")
            void calculatesOneThirdForThreeDaysRemaining() {
                LocalDateTime now = departureStart.minusDays(3);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(now.plusHours(24));
            }

            @Test
            @DisplayName("출발까지 1일 남으면 1/3인 8시간 뒤가 투표 기한이다")
            void calculatesOneThirdForOneDayRemaining() {
                LocalDateTime now = departureStart.minusDays(1);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(now.plusHours(8));
            }

            @Test
            @DisplayName("출발까지 12시간 남으면 1/3인 4시간이 최소치 6시간으로 보정된다")
            void floorsAtSixHoursForTwelveHoursRemaining() {
                LocalDateTime now = departureStart.minusHours(12);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(now.plusHours(6));
            }

            @Test
            @DisplayName("출발까지 3시간 남으면 최소치 6시간이 출발 시각으로 잘린다")
            void capsAtDepartureStartForThreeHoursRemaining() {
                LocalDateTime now = departureStart.minusHours(3);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(departureStart);
            }

            @Test
            @DisplayName("출발까지 1시간 남으면 최소치 6시간이 출발 시각으로 잘린다")
            void capsAtDepartureStartForOneHourRemaining() {
                LocalDateTime now = departureStart.minusHours(1);

                LocalDateTime deadline = PlaceCandidate.calculateVotingDeadline(room, now);

                assertThat(deadline).isEqualTo(departureStart);
            }

            @Test
            @DisplayName("출발 시각과 같거나 지났으면 출발 시각을 그대로 투표 기한으로 쓴다")
            void returnsDepartureStartWhenAtOrPastDeparture() {
                assertThat(PlaceCandidate.calculateVotingDeadline(room, departureStart))
                        .isEqualTo(departureStart);
                assertThat(
                                PlaceCandidate.calculateVotingDeadline(
                                        room, departureStart.plusHours(5)))
                        .isEqualTo(departureStart);
            }

            @Test
            @DisplayName("자유 방은 투표 기한이 없어 null을 돌려준다")
            void returnsNullForFreeRoom() {
                Room freeRoom =
                        Room.create(
                                "자유 여행",
                                "부산",
                                LocalDate.of(2027, 7, 1),
                                LocalDate.of(2027, 7, 3),
                                "FREE1234",
                                RoomType.FREE,
                                CLOCK);

                assertThat(PlaceCandidate.calculateVotingDeadline(freeRoom, NOW)).isNull();
            }
        }
    }

    @Nested
    class CanConfirm {

        @Nested
        class Success {

            @Test
            @DisplayName("기한 처리 전에는 활동 멤버 전원이 가고 싶어요일 때만 확정할 수 있다")
            void requiresUnanimousBeforeDeadlineProcessed() {
                PlaceCandidate candidate = newCandidate();

                assertThat(candidate.canConfirm(3, 0, 3)).isTrue();
                assertThat(candidate.canConfirm(1, 0, 1)).isTrue();
            }

            @Test
            @DisplayName("기한 처리 후에는 미응답을 제외한 응답자의 과반수 초과가 가고 싶어요면 확정할 수 있다")
            void requiresStrictMajorityOfRespondersAfterDeadlineProcessed() {
                PlaceCandidate candidate = newCandidate();
                candidate.markDeadlineProcessed(NOW);

                assertThat(candidate.canConfirm(1, 0, 4)).isTrue();
                assertThat(candidate.canConfirm(2, 1, 5)).isTrue();
                assertThat(candidate.canConfirm(3, 1, 4)).isTrue();
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("이미 확정된 후보는 기한 처리 여부와 무관하게 확정 가능 여부가 false다")
            void falseWhenAlreadyConfirmed() {
                PlaceCandidate candidate = newCandidate();
                candidate.confirm(CLOCK);

                assertThat(candidate.canConfirm(3, 0, 3)).isFalse();

                candidate.markDeadlineProcessed(NOW);
                assertThat(candidate.canConfirm(3, 0, 3)).isFalse();
            }

            @Test
            @DisplayName("기한 처리 전에는 한 명이라도 동의하지 않았거나 활동 멤버가 없으면 확정할 수 없다")
            void falseBeforeDeadlineWithoutFullAgreement() {
                PlaceCandidate candidate = newCandidate();

                assertThat(candidate.canConfirm(2, 0, 3)).isFalse();
                assertThat(candidate.canConfirm(2, 1, 3)).isFalse();
                assertThat(candidate.canConfirm(0, 0, 0)).isFalse();
            }

            @Test
            @DisplayName("기한 처리 후에는 응답자가 없거나 동점이거나 반대가 더 많으면 확정할 수 없다")
            void falseAfterDeadlineOnZeroTieOrMinority() {
                PlaceCandidate candidate = newCandidate();
                candidate.markDeadlineProcessed(NOW);

                assertThat(candidate.canConfirm(0, 0, 4)).isFalse();
                assertThat(candidate.canConfirm(1, 1, 4)).isFalse();
                assertThat(candidate.canConfirm(2, 2, 4)).isFalse();
                assertThat(candidate.canConfirm(1, 2, 4)).isFalse();
                assertThat(candidate.canConfirm(0, 1, 4)).isFalse();
            }
        }
    }
}
