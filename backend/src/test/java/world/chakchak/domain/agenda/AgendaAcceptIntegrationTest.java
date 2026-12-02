package world.chakchak.domain.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.agenda.entity.AgendaItem;
import world.chakchak.domain.agenda.entity.AgendaOption;
import world.chakchak.domain.agenda.entity.AgendaStatus;
import world.chakchak.domain.agenda.entity.AgendaSubject;
import world.chakchak.domain.agenda.entity.Vote;
import world.chakchak.domain.agenda.repository.AgendaItemRepository;
import world.chakchak.domain.agenda.repository.AgendaOptionRepository;
import world.chakchak.domain.agenda.repository.VoteRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.survey.entity.Pace;
import world.chakchak.domain.survey.entity.StayType;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.repository.UserRepository;

/**
 * V-10 미투표자를 뺀 만장일치 확정을 실제 서버에 HTTP로 보내, 과반이 같은 선지에 투표한 안건이 확정되고 방 상태까지 반영되는지 확인한다.
 *
 * <p>미투표자가 있어야 하므로 멤버는 민수, 지은, 소라 3명이고 과반은 2표다. 출발일은 오늘 + 30일이다.
 */
@IntegrationTest
class AgendaAcceptIntegrationTest {

    private static final String PASSWORD = "password123!";

    @LocalServerPort private int port;

    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomMemberRepository roomMemberRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AgendaItemRepository agendaItemRepository;
    @Autowired private AgendaOptionRepository agendaOptionRepository;
    @Autowired private VoteRepository voteRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private Clock clock;

    private final HttpClient client = HttpClient.newHttpClient();
    private final List<Long> roomIds = new ArrayList<>();

    private String minsuCookie;
    private User minsu;
    private User jieun;
    private User sora;

    // roomIn()이 저장한 방 멤버
    private RoomMember minsuMember;
    private RoomMember jieunMember;

    @BeforeEach
    void setUp() throws Exception {
        String minsuEmail = UUID.randomUUID() + "@example.com";
        minsuCookie = login(minsuEmail);
        minsu = userRepository.findByEmail(minsuEmail).orElseThrow();
        jieun = signedUpUser();
        sora = signedUpUser();
    }

    // FK 순서대로 지운다. 안건과 결정된 선지가 서로를 참조하므로 그 연결을 먼저 끊는다
    @AfterEach
    void tearDown() {
        for (Long roomId : roomIds) {
            String agendasOfRoom = "select id from agenda_item where plan_room_id = ?";
            jdbcTemplate.update(
                    "delete from vote where agenda_id in (" + agendasOfRoom + ")", roomId);
            jdbcTemplate.update(
                    "update agenda_item set resolved_option_id = null, resolved_at = null,"
                            + " status = 'EXPIRED' where plan_room_id = ?",
                    roomId);
            jdbcTemplate.update(
                    "delete from agenda_option where agenda_id in (" + agendasOfRoom + ")", roomId);
            jdbcTemplate.update("delete from agenda_item where plan_room_id = ?", roomId);
            jdbcTemplate.update("delete from change_log where plan_room_id = ?", roomId);
            jdbcTemplate.update("delete from plan_room_member where plan_room_id = ?", roomId);
            jdbcTemplate.update("delete from plan_room where id = ?", roomId);
        }
    }

    private User signedUpUser() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        login(email);
        return userRepository.findByEmail(email).orElseThrow();
    }

    /** 민수, 지은, 소라가 멤버인 방 */
    private Room roomIn(RoomStatus status) {
        LocalDate start = LocalDate.now(clock).plusDays(30);
        Room room =
                roomRepository.save(
                        Room.create(
                                "여름 여행",
                                "부산",
                                start,
                                start.plusDays(2),
                                UUID.randomUUID().toString().substring(0, 8),
                                status,
                                clock));
        roomIds.add(room.getId());
        minsuMember = roomMemberRepository.save(RoomMember.create(room, minsu, clock));
        jieunMember = roomMemberRepository.save(RoomMember.create(room, jieun, clock));
        roomMemberRepository.save(RoomMember.create(room, sora, clock));
        return room;
    }

    private AgendaItem votingAgenda(Room room, AgendaSubject subject, String title) {
        LocalDateTime now = LocalDateTime.now(clock);
        return agendaItemRepository.save(
                AgendaItem.create(room, subject, 1, title, 3, now, now.plusDays(3)));
    }

    /** 예산 안건에 60만원·100만원 선지를 두고 60만원 선지를 돌려준다 */
    private AgendaOption budgetOptions(AgendaItem budget) {
        AgendaOption low =
                agendaOptionRepository.save(AgendaOption.budget(budget, 600_000L, 0, null));
        agendaOptionRepository.save(AgendaOption.budget(budget, 1_000_000L, 1, null));
        return low;
    }

    private void vote(AgendaItem agenda, AgendaOption option, RoomMember member) {
        voteRepository.save(Vote.create(agenda, option, member, LocalDateTime.now(clock)));
    }

    // 숙소 타입·이동 강도는 설문 답이 하나뿐이라 투표 없이 결정된 것으로 둔다
    private void resolvedWithoutVote(Room room, AgendaSubject subject) {
        AgendaItem agenda = votingAgenda(room, subject, subject.name());
        AgendaOption option =
                agendaOptionRepository.save(
                        subject == AgendaSubject.STAY
                                ? AgendaOption.stay(agenda, StayType.HOTEL, 0)
                                : AgendaOption.pace(agenda, Pace.NORMAL, 0));
        agenda.resolveWithoutVote(option, LocalDateTime.now(clock));
        agendaItemRepository.save(agenda);
    }

    private AgendaStatus statusOf(AgendaItem agenda) {
        return agendaItemRepository.findById(agenda.getId()).orElseThrow().getStatus();
    }

    private RoomStatus statusOf(Room room) {
        return roomRepository.findById(room.getId()).orElseThrow().getStatus();
    }

    private HttpResponse<String> accept(Room room, AgendaItem agenda) throws Exception {
        return post(
                "/api/rooms/" + room.getId() + "/agendas/" + agenda.getId() + "/accept",
                "",
                minsuCookie);
    }

    @Nested
    class Accept {

        @Nested
        class Success {

            @Test
            @DisplayName("3명 중 2명이 같은 예산에 투표하고 1명이 투표하지 않았으면 마감 전에도 그 예산으로 확정하고 결정 기록을 남긴다")
            void acceptsVotingAgenda() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);
                vote(budget, low, jieunMember);

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body())
                        .contains("\"code\":\"AGENDA_ACCEPTED\"")
                        .contains("\"status\":\"RESOLVED\"");
                AgendaItem saved = agendaItemRepository.findById(budget.getId()).orElseThrow();
                assertThat(saved.getStatus()).isEqualTo(AgendaStatus.RESOLVED);
                assertThat(saved.getResolvedOptionId()).isEqualTo(low.getId());
                assertThat(statusOf(room)).isEqualTo(RoomStatus.SURVEYING);
                assertThat(
                                jdbcTemplate.queryForList(
                                        "select summary from change_log where plan_room_id = ?",
                                        String.class,
                                        room.getId()))
                        .singleElement()
                        .asString()
                        .endsWith("1회차 결정: " + low.getLabel());
            }

            @Test
            @DisplayName("마감으로 미결이 된 안건도 다음 회차가 열리기 전이면 과반이 고른 선지로 확정한다")
            void acceptsExpiredAgenda() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);
                vote(budget, low, jieunMember);
                budget.expire();
                agendaItemRepository.save(budget);

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(statusOf(budget)).isEqualTo(AgendaStatus.RESOLVED);
            }

            @Test
            @DisplayName("확정으로 설문 안건 세 개가 모두 결정되면 방이 PLANNING으로 넘어간다")
            void startsPlanningWhenAllSurveySubjectsResolved() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                resolvedWithoutVote(room, AgendaSubject.STAY);
                resolvedWithoutVote(room, AgendaSubject.PACE);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);
                vote(budget, low, jieunMember);

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(statusOf(room)).isEqualTo(RoomStatus.PLANNING);
            }

            @Test
            @DisplayName("일정을 짜는 중인 방의 자유 안건도 과반이 같은 선지면 확정하고 방은 PLANNING에 머문다")
            void acceptsCustomAgendaWhilePlanning() throws Exception {
                Room room = roomIn(RoomStatus.PLANNING);
                AgendaItem custom = votingAgenda(room, AgendaSubject.CUSTOM, "렌터카");
                List<AgendaOption> options =
                        agendaOptionRepository.saveAll(
                                AgendaOption.customOptions(custom, List.of("빌린다", "안 빌린다")));
                vote(custom, options.getFirst(), minsuMember);
                vote(custom, options.getFirst(), jieunMember);

                HttpResponse<String> response = accept(room, custom);

                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(statusOf(custom)).isEqualTo(AgendaStatus.RESOLVED);
                assertThat(statusOf(room)).isEqualTo(RoomStatus.PLANNING);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("3명 중 1명만 투표했으면 과반이 아니라 409 AGENDA_NOT_ACCEPTABLE이고 투표 중으로 남는다")
            void rejectsWithoutMajority() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(409);
                assertThat(response.body()).contains("\"code\":\"AGENDA_NOT_ACCEPTABLE\"");
                assertThat(statusOf(budget)).isEqualTo(AgendaStatus.VOTING);
            }

            @Test
            @DisplayName("투표한 2명의 표가 갈렸으면 409 AGENDA_NOT_ACCEPTABLE이다")
            void rejectsSplitVotes() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                AgendaOption high =
                        agendaOptionRepository
                                .findAllByAgendaItemIdOrderByDisplayIndexAsc(budget.getId())
                                .getLast();
                vote(budget, low, minsuMember);
                vote(budget, high, jieunMember);

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(409);
                assertThat(response.body()).contains("\"code\":\"AGENDA_NOT_ACCEPTABLE\"");
            }

            @Test
            @DisplayName(
                    "미결 회차에서 같은 표를 낸 지은이 방을 나갔으면 그 표를 빼서 과반이 안 되므로 409 AGENDA_NOT_ACCEPTABLE이다")
            void excludesVotesOfLeftMembers() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);
                vote(budget, low, jieunMember);
                budget.expire();
                agendaItemRepository.save(budget);
                // 미결 회차의 표는 기록으로 남고, 퇴장은 투표 중인 안건만 정리하므로 지은의 표가 그대로 있다
                jdbcTemplate.update(
                        "update plan_room_member set left_at = ? where id = ?",
                        LocalDateTime.now(clock),
                        jieunMember.getId());

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(409);
                assertThat(response.body()).contains("\"code\":\"AGENDA_NOT_ACCEPTABLE\"");
                assertThat(statusOf(budget)).isEqualTo(AgendaStatus.EXPIRED);
            }

            @Test
            @DisplayName("이미 다음 회차가 열린 회차는 409 AGENDA_ALREADY_REOPENED와 새 회차 id로 응답한다")
            void rejectsAlreadyReopened() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);
                vote(budget, low, jieunMember);
                AgendaItem next =
                        agendaItemRepository.save(
                                budget.openNextRound(3, LocalDateTime.now(clock)));
                agendaItemRepository.save(budget);

                HttpResponse<String> response = accept(room, budget);

                assertThat(response.statusCode()).isEqualTo(409);
                assertThat(response.body())
                        .contains("\"code\":\"AGENDA_ALREADY_REOPENED\"")
                        .contains("\"agendaId\":" + next.getId());
                assertThat(statusOf(budget)).isEqualTo(AgendaStatus.EXPIRED);
            }
        }
    }

    @Nested
    class Read {

        @Nested
        class Success {

            @Test
            @DisplayName("과반이 같은 선지에 투표했으면 안건 상세와 목록의 acceptableOptionId가 그 선지다")
            void showsAcceptableOption() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);
                vote(budget, low, jieunMember);
                String path = "/api/rooms/" + room.getId() + "/agendas";

                assertThat(get(path + "/" + budget.getId()).body())
                        .contains("\"acceptableOptionId\":" + low.getId());
                assertThat(get(path).body()).contains("\"acceptableOptionId\":" + low.getId());
            }

            @Test
            @DisplayName("투표가 과반에 못 미치면 acceptableOptionId가 응답에 없다")
            void hidesAcceptableOptionWithoutMajority() throws Exception {
                Room room = roomIn(RoomStatus.SURVEYING);
                AgendaItem budget = votingAgenda(room, AgendaSubject.BUDGET, "예산을 정해주세요");
                AgendaOption low = budgetOptions(budget);
                vote(budget, low, minsuMember);

                assertThat(get("/api/rooms/" + room.getId() + "/agendas/" + budget.getId()).body())
                        .doesNotContain("\"acceptableOptionId\":" + low.getId());
            }
        }
    }

    private String login(String email) throws Exception {
        post(
                "/api/auth/signup",
                "{\"email\":\"" + email + "\",\"name\":\"여행자\",\"password\":\"" + PASSWORD + "\"}",
                null);
        HttpResponse<String> login =
                post(
                        "/api/auth/login",
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}",
                        null);
        return login.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("SESSION="))
                .map(value -> value.split(";", 2)[0])
                .findFirst()
                .orElseThrow();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Cookie", minsuCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body, String cookie) throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
