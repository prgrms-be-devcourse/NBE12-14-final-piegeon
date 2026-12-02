package world.chakchak.domain.place;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.ChangeLog;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.repository.ChangeLogRepository;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.entity.PlaceReaction;
import world.chakchak.domain.place.entity.PlaceReactionType;
import world.chakchak.domain.place.repository.PlaceCandidateRepository;
import world.chakchak.domain.place.repository.PlaceReactionRepository;
import world.chakchak.domain.place.service.PlaceDeadlineService;
import world.chakchak.domain.room.dto.SummaryResponse;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.room.service.RoomSummaryService;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.repository.UserRepository;

/** 장소 투표 기한 만료 미응답 처리 서비스 통합 테스트. 실제 MySQL에서 방 잠금·미응답 부여·멱등·요약 연동을 확인한다. */
@IntegrationTest
class PlaceDeadlineServiceIntegrationTest {

    @Autowired private PlaceDeadlineService placeDeadlineService;
    @Autowired private PlaceCandidateRepository placeCandidateRepository;
    @Autowired private PlaceReactionRepository placeReactionRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomMemberRepository roomMemberRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ChangeLogRepository changeLogRepository;
    @Autowired private RoomSummaryService roomSummaryService;
    @Autowired private Clock clock;

    @Nested
    class Process {

        @Nested
        class Success {

            @Test
            @DisplayName("투표 기한이 지난 후보의 미응답 활동 멤버만 ABSTAIN으로 채우고 시스템 활동 기록을 남기며 자동 확정하지 않는다")
            void marksNonRespondersAsAbstainAndRecordsChangeLog() {
                Room room = saveRoom(RoomType.COORDINATED, RoomStatus.PLANNING);
                RoomMember minsu = saveMember(room, "민수");
                RoomMember jiyoung = saveMember(room, "지영");
                RoomMember chulsu = saveMember(room, "철수");
                RoomMember leftMember = saveMember(room, "떠난사람");
                leave(leftMember);

                LocalDateTime pastDeadline = LocalDateTime.now(clock).minusMinutes(5);
                PlaceCandidate candidate =
                        saveCandidate(room, minsu, "place-due", "광장시장", pastDeadline);
                placeReactionRepository.saveAndFlush(
                        PlaceReaction.create(candidate, minsu, PlaceReactionType.WANT));
                placeReactionRepository.saveAndFlush(
                        PlaceReaction.create(candidate, jiyoung, PlaceReactionType.NOPE));

                assertThat(placeDeadlineService.findRoomIdsWithDueCandidates())
                        .contains(room.getId());

                placeDeadlineService.processRoomDeadlines(room.getId());

                PlaceCandidate processed =
                        placeCandidateRepository.findById(candidate.getId()).orElseThrow();
                assertThat(processed.isDeadlineProcessed()).isTrue();
                assertThat(processed.getDeadlineProcessedAt()).isNotNull();
                assertThat(processed.isConfirmed()).isFalse();

                List<PlaceReaction> reactions =
                        placeReactionRepository.findAllByPlaceCandidate(processed);
                assertThat(reactions)
                        .extracting(r -> r.getMember().getId(), PlaceReaction::getReaction)
                        .containsExactlyInAnyOrder(
                                tuple(minsu.getId(), PlaceReactionType.WANT),
                                tuple(jiyoung.getId(), PlaceReactionType.NOPE),
                                tuple(chulsu.getId(), PlaceReactionType.ABSTAIN));

                List<ChangeLog> logs =
                        changeLogRepository
                                .findAllByRoom_IdOrderByIdDesc(room.getId(), PageRequest.of(0, 10))
                                .getContent();
                assertThat(logs).hasSize(1);
                ChangeLog log = logs.getFirst();
                assertThat(log.getActor()).isNull();
                assertThat(log.getEntityType()).isEqualTo(EntityType.PLACE_CANDIDATE);
                assertThat(log.getEntityId()).isEqualTo(candidate.getId());
                assertThat(log.getEventKind()).isEqualTo(EventKind.PLACE_DEADLINE_PROCESSED);
                assertThat(log.getActionStatus()).isEqualTo(ActionStatus.UPDATE);
                assertThat(log.getSummary()).isEqualTo("광장시장: 투표 기한이 지나 미응답 처리됐어요");
            }

            @Test
            @DisplayName("활동 멤버 전원이 이미 반응한 후보도 기한이 지나면 처리 시각과 활동 기록을 남긴다")
            void marksProcessedEvenWhenEveryoneAlreadyReacted() {
                Room room = saveRoom(RoomType.COORDINATED, RoomStatus.PLANNING);
                RoomMember minsu = saveMember(room, "민수");
                RoomMember jiyoung = saveMember(room, "지영");
                PlaceCandidate candidate =
                        saveCandidate(
                                room,
                                minsu,
                                "place-all-reacted",
                                "남산타워",
                                LocalDateTime.now(clock).minusMinutes(1));
                placeReactionRepository.saveAndFlush(
                        PlaceReaction.create(candidate, minsu, PlaceReactionType.WANT));
                placeReactionRepository.saveAndFlush(
                        PlaceReaction.create(candidate, jiyoung, PlaceReactionType.NOPE));

                placeDeadlineService.processRoomDeadlines(room.getId());

                PlaceCandidate processed =
                        placeCandidateRepository.findById(candidate.getId()).orElseThrow();
                assertThat(processed.isDeadlineProcessed()).isTrue();
                assertThat(placeReactionRepository.findAllByPlaceCandidate(processed))
                        .extracting(PlaceReaction::getReaction)
                        .containsExactlyInAnyOrder(PlaceReactionType.WANT, PlaceReactionType.NOPE);
                assertThat(
                                changeLogRepository
                                        .findAllByRoom_IdOrderByIdDesc(
                                                room.getId(), PageRequest.of(0, 10))
                                        .getContent())
                        .hasSize(1);
            }

            @Test
            @DisplayName("이미 처리한 방에 다시 실행해도 ABSTAIN이나 활동 기록이 중복 생성되지 않는다")
            void isIdempotent() {
                Room room = saveRoom(RoomType.COORDINATED, RoomStatus.PLANNING);
                RoomMember minsu = saveMember(room, "민수");
                saveMember(room, "지영");
                PlaceCandidate candidate =
                        saveCandidate(
                                room,
                                minsu,
                                "place-idem",
                                "경복궁",
                                LocalDateTime.now(clock).minusHours(1));
                placeReactionRepository.saveAndFlush(
                        PlaceReaction.create(candidate, minsu, PlaceReactionType.WANT));

                placeDeadlineService.processRoomDeadlines(room.getId());
                LocalDateTime firstProcessedAt =
                        placeCandidateRepository
                                .findById(candidate.getId())
                                .orElseThrow()
                                .getDeadlineProcessedAt();

                assertThat(placeDeadlineService.findRoomIdsWithDueCandidates())
                        .doesNotContain(room.getId());

                placeDeadlineService.processRoomDeadlines(room.getId());

                assertThat(
                                placeCandidateRepository
                                        .findById(candidate.getId())
                                        .orElseThrow()
                                        .getDeadlineProcessedAt())
                        .isEqualTo(firstProcessedAt);
                assertThat(placeReactionRepository.findAllByPlaceCandidate(candidate)).hasSize(2);
                assertThat(
                                changeLogRepository
                                        .findAllByRoom_IdOrderByIdDesc(
                                                room.getId(), PageRequest.of(0, 10))
                                        .getContent())
                        .hasSize(1);
            }

            @Test
            @DisplayName("기한 전·확정 완료·자유 방·비PLANNING 방 후보는 처리 대상에서 제외한다")
            void ignoresIneligibleCandidates() {
                LocalDateTime past = LocalDateTime.now(clock).minusMinutes(10);
                LocalDateTime future = LocalDateTime.now(clock).plusHours(2);

                Room planningRoom = saveRoom(RoomType.COORDINATED, RoomStatus.PLANNING);
                RoomMember m1 = saveMember(planningRoom, "민수");
                saveMember(planningRoom, "지영");
                PlaceCandidate notDue = saveCandidate(planningRoom, m1, "p-future", "미래장소", future);
                PlaceCandidate confirmed =
                        saveCandidate(planningRoom, m1, "p-confirmed", "확정장소", past);
                confirmed.confirm(clock);
                placeCandidateRepository.saveAndFlush(confirmed);

                Room freeRoom = saveRoom(RoomType.FREE, RoomStatus.PLANNING);
                RoomMember m2 = saveMember(freeRoom, "철수");
                PlaceCandidate freeCandidate = saveCandidate(freeRoom, m2, "p-free", "자유장소", past);

                Room reviewingRoom = saveRoom(RoomType.COORDINATED, RoomStatus.REVIEWING);
                RoomMember m3 = saveMember(reviewingRoom, "영희");
                PlaceCandidate reviewingCandidate =
                        saveCandidate(reviewingRoom, m3, "p-review", "검토장소", past);

                List<Long> dueRooms = placeDeadlineService.findRoomIdsWithDueCandidates();
                assertThat(dueRooms)
                        .doesNotContain(
                                planningRoom.getId(), freeRoom.getId(), reviewingRoom.getId());

                placeDeadlineService.processRoomDeadlines(planningRoom.getId());
                placeDeadlineService.processRoomDeadlines(freeRoom.getId());
                placeDeadlineService.processRoomDeadlines(reviewingRoom.getId());

                assertThat(
                                placeCandidateRepository
                                        .findById(notDue.getId())
                                        .orElseThrow()
                                        .isDeadlineProcessed())
                        .isFalse();
                assertThat(
                                placeCandidateRepository
                                        .findById(confirmed.getId())
                                        .orElseThrow()
                                        .isDeadlineProcessed())
                        .isFalse();
                assertThat(
                                placeCandidateRepository
                                        .findById(freeCandidate.getId())
                                        .orElseThrow()
                                        .isDeadlineProcessed())
                        .isFalse();
                assertThat(
                                placeCandidateRepository
                                        .findById(reviewingCandidate.getId())
                                        .orElseThrow()
                                        .isDeadlineProcessed())
                        .isFalse();
            }

            @Test
            @DisplayName("미응답 처리로 기록된 PLACE_DEADLINE_PROCESSED는 비접속 요약 API에 포함된다")
            void appearsInUnreadRoomSummary() {
                Room room = saveRoom(RoomType.COORDINATED, RoomStatus.PLANNING);
                RoomMember minsu = saveMember(room, "민수");
                RoomMember jiyoung = saveMember(room, "지영");
                PlaceCandidate candidate =
                        saveCandidate(
                                room,
                                minsu,
                                "place-summary",
                                "광장시장",
                                LocalDateTime.now(clock).minusMinutes(5));
                placeReactionRepository.saveAndFlush(
                        PlaceReaction.create(candidate, minsu, PlaceReactionType.WANT));

                placeDeadlineService.processRoomDeadlines(room.getId());

                SummaryResponse summary =
                        roomSummaryService.getSummary(room.getId(), jiyoung.getUser().getId());

                assertThat(summary.groups())
                        .extracting(
                                SummaryResponse.SummaryGroup::kind,
                                SummaryResponse.SummaryGroup::count,
                                SummaryResponse.SummaryGroup::lines)
                        .contains(
                                tuple(
                                        SummaryResponse.Kind.PLACE_DEADLINE_PROCESSED,
                                        1L,
                                        List.of("광장시장: 투표 기한이 지나 미응답 처리됐어요")));
            }
        }
    }

    private Room saveRoom(RoomType type, RoomStatus status) {
        String code = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Room room =
                type == RoomType.FREE
                        ? Room.create(
                                "여행",
                                "서울",
                                LocalDate.of(2027, 7, 1),
                                LocalDate.of(2027, 7, 3),
                                code,
                                RoomType.FREE,
                                clock)
                        : Room.create(
                                "여행",
                                "서울",
                                LocalDate.of(2027, 7, 1),
                                LocalDate.of(2027, 7, 3),
                                code,
                                status,
                                clock);
        return roomRepository.saveAndFlush(room);
    }

    private RoomMember saveMember(Room room, String name) {
        User user =
                userRepository.saveAndFlush(
                        User.create(UUID.randomUUID() + "@example.com", name, "hashed-password"));
        return roomMemberRepository.saveAndFlush(RoomMember.create(room, user, clock));
    }

    private void leave(RoomMember member) {
        member.leave(LocalDateTime.now(clock));
        roomMemberRepository.saveAndFlush(member);
    }

    private PlaceCandidate saveCandidate(
            Room room,
            RoomMember suggestedBy,
            String googlePlaceId,
            String name,
            LocalDateTime votingDeadlineAt) {
        return placeCandidateRepository.saveAndFlush(
                PlaceCandidate.create(
                        room,
                        googlePlaceId,
                        name,
                        "market",
                        "서울 종로구",
                        "https://maps.google.com/?cid=1",
                        null,
                        suggestedBy,
                        votingDeadlineAt));
    }
}
