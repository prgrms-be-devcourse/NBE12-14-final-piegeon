package world.chakchak.domain.room;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.ChangeLog;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.repository.ChangeLogRepository;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.repository.PlaceCandidateRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.repository.UserRepository;

@IntegrationTest
class SummaryApiIntegrationTest {

    private static final String PASSWORD = "password123!";

    @LocalServerPort private int port;

    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomMemberRepository roomMemberRepository;
    @Autowired private ChangeLogRepository changeLogRepository;
    @Autowired private PlaceCandidateRepository placeCandidateRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private Clock clock;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManagerFactory entityManagerFactory;

    private final HttpClient client = HttpClient.newHttpClient();

    @Nested
    class Read {

        @Nested
        class Success {

            @Test
            @DisplayName("요약 응답에서 현재 요청자의 변경은 제외한다")
            void excludesChangesMadeByCurrentRequester() throws Exception {
                String email = uniqueEmail();
                String cookie = login(email);
                User currentUser = userRepository.findByEmail(email).orElseThrow();
                Room room = saveRoom();
                RoomMember current = join(room, currentUser);
                RoomMember other = join(room, saveUser());
                LocalDateTime since = LocalDateTime.now(clock).minusHours(1);
                jdbcTemplate.update(
                        "update plan_room_member set last_seen_at = ? where id = ?",
                        since,
                        current.getId());

                saveChange(room, current, EventKind.AGENDA_OPENED, "내 변경");
                saveChange(room, other, EventKind.AGENDA_OPENED, "다른 멤버의 변경");

                HttpResponse<String> response =
                        get("/api/rooms/" + room.getId() + "/summary", cookie);

                assertThat(response.statusCode()).isEqualTo(200);
                JsonNode data = objectMapper.readTree(response.body()).path("data");
                assertThat(data.path("totalChanges").asLong()).isEqualTo(1);
                assertThat(textLines(data.path("groups").get(0).path("lines")))
                        .containsExactly("다른 멤버의 변경");
            }

            @Test
            @DisplayName("종류 순서와 문구를 ID 순으로 제한하고 장소 기록 수와 일정 날짜 건수를 유지한다")
            void preservesSummaryOrderingCountsAndLines() throws Exception {
                String email = uniqueEmail();
                String cookie = login(email);
                User currentUser = userRepository.findByEmail(email).orElseThrow();
                Room room = saveRoom();
                RoomMember current = join(room, currentUser);
                RoomMember other = join(room, saveUser());
                LocalDateTime since =
                        LocalDateTime.now(clock).minusDays(20).truncatedTo(ChronoUnit.MICROS);
                jdbcTemplate.update(
                        "update plan_room_member set last_seen_at = ? where id = ?",
                        since,
                        current.getId());

                LocalDate firstScheduleDate = LocalDate.now(clock).minusDays(6);
                saveChange(room, other, EventKind.AGENDA_RESOLVED, "결정 문구 1");
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 1",
                        firstScheduleDate.atTime(9, 0));
                saveChange(room, other, EventKind.AGENDA_OPENED, "안건 문구 1");
                saveChange(room, other, EventKind.PLACE_REGISTERED, "삭제된 장소", 9_999_999L);
                saveChange(room, other, EventKind.AGENDA_RESOLVED, "결정 문구 2");
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 2",
                        firstScheduleDate.plusDays(1).atTime(9, 0));
                for (int index = 1; index <= 6; index++) {
                    saveChange(room, other, EventKind.PLACE_REGISTERED, "활성 장소 " + index);
                }
                saveChange(room, other, EventKind.AGENDA_RESOLVED, "결정 문구 3");
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 3",
                        firstScheduleDate.atTime(12, 0));
                saveChange(room, other, EventKind.AGENDA_RESOLVED, "결정 문구 4");
                saveChange(room, other, EventKind.AGENDA_RESOLVED, "결정 문구 5");
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 4",
                        firstScheduleDate.plusDays(2).atTime(9, 0));
                saveChange(room, other, EventKind.AGENDA_RESOLVED, "결정 문구 6");
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 5",
                        firstScheduleDate.plusDays(3).atTime(9, 0));
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 6",
                        firstScheduleDate.plusDays(4).atTime(9, 0));
                saveChangeAt(
                        room,
                        other,
                        EventKind.SCHEDULE_CHANGED,
                        "일정 7",
                        firstScheduleDate.plusDays(5).atTime(9, 0));

                Statistics statistics =
                        entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
                // 통계는 이 요청 동안만 켠다. 설정으로 켜면 이 클래스만 컨텍스트를 새로 띄운다
                statistics.clear();
                statistics.setStatisticsEnabled(true);
                LocalDateTime requestStartedAt = LocalDateTime.now(clock);
                HttpResponse<String> response;
                long summaryStatementCount;
                try {
                    response = get("/api/rooms/" + room.getId() + "/summary", cookie);
                    summaryStatementCount = statistics.getPrepareStatementCount();
                } finally {
                    statistics.setStatisticsEnabled(false);
                }
                LocalDateTime requestFinishedAt = LocalDateTime.now(clock);

                assertThat(response.statusCode()).isEqualTo(200);
                JsonNode body = objectMapper.readTree(response.body());
                assertThat(body.path("success").asBoolean()).isTrue();
                assertThat(body.path("code").asText()).isEqualTo("ROOM_SUMMARY_FETCHED");
                assertThat(body.has("message")).isFalse();
                JsonNode data = body.path("data");
                assertThat(data.size()).isEqualTo(5);
                assertThat(data.has("since")).isTrue();
                assertThat(data.has("until")).isTrue();
                assertThat(data.has("totalChanges")).isTrue();
                assertThat(data.has("groups")).isTrue();
                assertThat(data.has("needsMyAction")).isTrue();
                assertThat(LocalDateTime.parse(data.path("since").asText())).isEqualTo(since);
                LocalDateTime until = LocalDateTime.parse(data.path("until").asText());
                assertThat(until).isBetween(requestStartedAt, requestFinishedAt);
                // Fourteen non-place records plus seven place-registration records, including
                // the deleted place.
                assertThat(data.path("totalChanges").asLong()).isEqualTo(21);
                JsonNode groups = data.path("groups");
                assertThat(groups.size()).isEqualTo(4);
                assertThat(groups.get(0).path("kind").asText()).isEqualTo("AGENDA_RESOLVED");
                assertThat(groups.get(0).path("count").asLong()).isEqualTo(6);
                assertThat(textLines(groups.get(0).path("lines")))
                        .containsExactly("결정 문구 1", "결정 문구 2", "결정 문구 3", "결정 문구 4", "결정 문구 5");
                assertThat(groups.get(1).path("kind").asText()).isEqualTo("SCHEDULE_CHANGED");
                assertThat(groups.get(1).path("count").asLong()).isEqualTo(7);
                assertThat(textLines(groups.get(1).path("lines")))
                        .containsExactly(
                                firstScheduleDate + " 일정 2건 변경",
                                firstScheduleDate.plusDays(1) + " 일정 1건 변경",
                                firstScheduleDate.plusDays(2) + " 일정 1건 변경",
                                firstScheduleDate.plusDays(3) + " 일정 1건 변경",
                                firstScheduleDate.plusDays(4) + " 일정 1건 변경");
                assertThat(groups.get(2).path("kind").asText()).isEqualTo("AGENDA_OPENED");
                assertThat(textLines(groups.get(2).path("lines"))).containsExactly("안건 문구 1");
                assertThat(groups.get(3).path("kind").asText()).isEqualTo("PLACE_REGISTERED");
                assertThat(groups.get(3).path("count").asLong()).isEqualTo(6);
                assertThat(textLines(groups.get(3).path("lines")))
                        .containsExactly("활성 장소 1", "활성 장소 2", "활성 장소 3", "활성 장소 4", "활성 장소 5");
                assertThat(data.path("needsMyAction").has("surveyNotSubmitted")).isTrue();
                assertThat(data.path("needsMyAction").has("unvotedAgendas")).isTrue();
                assertThat(data.path("needsMyAction").path("surveyNotSubmitted").asBoolean())
                        .isTrue();
                assertThat(data.path("needsMyAction").path("unvotedAgendas").isEmpty()).isTrue();
                assertThat(
                                roomMemberRepository
                                        .findById(current.getId())
                                        .orElseThrow()
                                        .getLastSeenAt())
                        .isEqualTo(since);
                assertThat(summaryStatementCount).isEqualTo(6);
            }

            @Test
            @DisplayName("자유 방의 요약은 설문 제출을 할 일로 알리지 않고 메모 보드 변경을 묶어 보여 준다")
            void doesNotAskSurveyInFreeRoom() throws Exception {
                String email = uniqueEmail();
                String cookie = login(email);
                LocalDate start = LocalDate.now(clock).plusDays(10);
                Room room =
                        roomRepository.saveAndFlush(
                                Room.create(
                                        "자유 여행",
                                        "부산",
                                        start,
                                        start.plusDays(1),
                                        UUID.randomUUID().toString().substring(0, 8),
                                        RoomType.FREE,
                                        clock));
                RoomMember current = join(room, userRepository.findByEmail(email).orElseThrow());
                RoomMember other = join(room, saveUser());
                jdbcTemplate.update(
                        "update plan_room_member set last_seen_at = ? where id = ?",
                        LocalDateTime.now(clock).minusHours(2),
                        current.getId());
                saveChange(room, other, EventKind.MEMO_BOARD_CHANGED, "준비물: 메모가 추가됐어요");

                HttpResponse<String> response =
                        get("/api/rooms/" + room.getId() + "/summary", cookie);

                assertThat(response.statusCode()).isEqualTo(200);
                JsonNode data = objectMapper.readTree(response.body()).path("data");
                assertThat(data.path("needsMyAction").path("surveyNotSubmitted").asBoolean())
                        .isFalse();
                JsonNode groups = data.path("groups");
                assertThat(groups.size()).isEqualTo(1);
                assertThat(groups.get(0).path("kind").asText()).isEqualTo("MEMO_BOARD_CHANGED");
                assertThat(groups.get(0).path("lines").get(0).asText()).isEqualTo("준비물: 메모가 추가됐어요");
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("로그인하지 않으면 요약을 조회할 수 없다")
            void requiresLogin() throws Exception {
                HttpResponse<String> response = get("/api/rooms/1/summary", null);
                assertThat(response.statusCode()).isEqualTo(401);
                assertThat(response.body()).contains("UNAUTHORIZED");
            }

            @Test
            @DisplayName("숫자가 아닌 방 식별자는 INVALID_INPUT으로 응답한다")
            void rejectsNonNumericRoomId() throws Exception {
                HttpResponse<String> response =
                        get("/api/rooms/not-a-number/summary", login(uniqueEmail()));
                assertThat(response.statusCode()).isEqualTo(400);
                assertThat(response.body()).contains("INVALID_INPUT");
            }

            @Test
            @DisplayName("없는 방은 ROOM_NOT_FOUND로 응답한다")
            void returnsRoomNotFound() throws Exception {
                HttpResponse<String> response =
                        get("/api/rooms/9223372036854775807/summary", login(uniqueEmail()));
                assertThat(response.statusCode()).isEqualTo(404);
                assertThat(response.body()).contains("ROOM_NOT_FOUND");
            }

            @Test
            @DisplayName("비멤버와 탈퇴 멤버는 FORBIDDEN으로 응답한다")
            void forbidsNonMembersAndDepartedMembers() throws Exception {
                String email = uniqueEmail();
                String cookie = login(email);
                Room room = saveRoom();
                User user = userRepository.findByEmail(email).orElseThrow();
                RoomMember departed = join(room, user);
                jdbcTemplate.update(
                        "update plan_room_member set left_at = ? where id = ?",
                        LocalDateTime.now(clock),
                        departed.getId());
                Room otherRoom = saveRoom();
                join(otherRoom, saveUser());

                for (Room target : List.of(room, otherRoom)) {
                    HttpResponse<String> response =
                            get("/api/rooms/" + target.getId() + "/summary", cookie);
                    assertThat(response.statusCode()).isEqualTo(403);
                    assertThat(response.body()).contains("FORBIDDEN");
                }
            }
        }
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).GET();
        if (cookie != null) request.header("Cookie", cookie);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body, String cookie) throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) request.header("Cookie", cookie);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private String login(String email) throws Exception {
        String body =
                "{\"email\":\"" + email + "\",\"name\":\"테스터\",\"password\":\"" + PASSWORD + "\"}";
        post("/api/auth/signup", body, null);
        HttpResponse<String> response = post("/api/auth/login", body, null);
        return response.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("SESSION="))
                .map(value -> value.split(";", 2)[0])
                .findFirst()
                .orElseThrow();
    }

    private Room saveRoom() {
        LocalDate start = LocalDate.now(clock).plusDays(10);
        return roomRepository.saveAndFlush(
                Room.create(
                        "요약 테스트",
                        "부산",
                        start,
                        start.plusDays(2),
                        UUID.randomUUID().toString().replace("-", "").substring(0, 8),
                        RoomStatus.PLANNING,
                        clock));
    }

    private RoomMember join(Room room, User user) {
        return roomMemberRepository.saveAndFlush(RoomMember.create(room, user, clock));
    }

    private User saveUser() {
        return userRepository.saveAndFlush(User.create(uniqueEmail(), "동행자", "hashed-password"));
    }

    private void saveChange(Room room, RoomMember actor, EventKind kind, String summary) {
        saveChange(room, actor, kind, summary, null);
    }

    private void saveChange(
            Room room, RoomMember actor, EventKind kind, String summary, Long placeId) {
        boolean placeRegistered = kind == EventKind.PLACE_REGISTERED;
        changeLogRepository.save(
                ChangeLog.create(
                        room,
                        actor,
                        placeRegistered ? EntityType.PLACE_CANDIDATE : EntityType.AGENDA,
                        // 지워진 장소의 등록 기록은 요약에서 빠지므로, 실제 후보를 저장하고 그 id로 남긴다
                        placeRegistered
                                ? placeId == null
                                        ? savePlace(room, actor, summary).getId()
                                        : placeId
                                : 1L,
                        kind,
                        ActionStatus.CREATE,
                        summary));
    }

    private void saveChangeAt(
            Room room, RoomMember actor, EventKind kind, String summary, LocalDateTime createdAt) {
        ChangeLog saved = saveChangeAndReturn(room, actor, kind, summary);
        jdbcTemplate.update(
                "update change_log set created_at = ? where id = ?", createdAt, saved.getId());
    }

    private ChangeLog saveChangeAndReturn(
            Room room, RoomMember actor, EventKind kind, String summary) {
        return changeLogRepository.save(
                ChangeLog.create(
                        room, actor, EntityType.AGENDA, 1L, kind, ActionStatus.CREATE, summary));
    }

    private List<String> textLines(JsonNode lines) {
        List<String> values = new java.util.ArrayList<>();
        lines.forEach(line -> values.add(line.asText()));
        return values;
    }

    private PlaceCandidate savePlace(Room room, RoomMember suggestedBy, String name) {
        return placeCandidateRepository.saveAndFlush(
                PlaceCandidate.create(
                        room,
                        "place-" + UUID.randomUUID(),
                        name,
                        "market",
                        "부산",
                        "https://maps.google.com/?cid=1",
                        null,
                        suggestedBy));
    }

    private String uniqueEmail() {
        return UUID.randomUUID() + "@example.com";
    }
}
