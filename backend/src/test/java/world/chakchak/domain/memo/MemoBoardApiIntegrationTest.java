package world.chakchak.domain.memo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import world.chakchak.IntegrationTest;

/** 메모 보드 API를 실제 서버에 HTTP로 보내 응답 코드, 권한, 방 종류 검사, 활동 전달을 확인한다. */
@IntegrationTest
class MemoBoardApiIntegrationTest {

    private static final String PASSWORD = "password123!";

    @LocalServerPort private int port;

    @Autowired private ObjectMapper objectMapper;

    private final HttpClient client = HttpClient.newHttpClient();

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("자유 방 멤버가 메모 카테고리와 메모를 추가하면 201과 각 성공 코드를 받고 보드에 순서대로 보인다")
            void addsCategoryAndMemoAndReadsBoard() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                String member = login("지영");
                assertThat(join(room, member).statusCode()).isEqualTo(200);

                HttpResponse<String> category = addCategory(room, "  준비물 ", owner);
                long categoryId = data(category).path("categoryId").longValue();
                HttpResponse<String> memo = addMemo(room, categoryId, "여권", member);
                addMemo(room, categoryId, "충전기", owner);
                addCategory(room, "예산", member);
                HttpResponse<String> board = send("GET", boardPath(room), null, member);

                assertThat(category.statusCode()).isEqualTo(201);
                assertThat(code(category)).isEqualTo("MEMO_CATEGORY_CREATED");
                assertThat(data(category).path("name").stringValue()).isEqualTo("준비물");
                assertThat(data(category).path("createdBy").path("name").stringValue())
                        .isEqualTo("민수");
                assertThat(data(category).path("memos").isEmpty()).isTrue();
                assertThat(memo.statusCode()).isEqualTo(201);
                assertThat(code(memo)).isEqualTo("MEMO_CREATED");
                assertThat(data(memo).path("categoryId").longValue()).isEqualTo(categoryId);
                assertThat(data(memo).path("writtenBy").path("name").stringValue()).isEqualTo("지영");
                assertThat(data(memo).has("sortOrder")).isFalse();

                assertThat(board.statusCode()).isEqualTo(200);
                assertThat(code(board)).isEqualTo("MEMO_BOARD_FETCHED");
                JsonNode categories = data(board).path("categories");
                assertThat(categories.size()).isEqualTo(2);
                assertThat(categories.get(0).path("name").stringValue()).isEqualTo("준비물");
                assertThat(categories.get(0).path("memos").get(0).path("content").stringValue())
                        .isEqualTo("여권");
                assertThat(categories.get(0).path("memos").get(1).path("content").stringValue())
                        .isEqualTo("충전기");
                assertThat(categories.get(1).path("name").stringValue()).isEqualTo("예산");
            }

            @Test
            @DisplayName("메모 보드를 바꾸면 다른 멤버의 방 활동 스트림에 activity로 전달된다")
            void sendsActivityToOtherMembers() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                String member = login("지영");
                join(room, member);

                HttpResponse<InputStream> stream = openStream(room, member);
                try (SseReader reader = new SseReader(stream.body())) {
                    assertThat(reader.readEvent()).contains("event:connected");

                    HttpResponse<String> added = addCategory(room, "준비물", owner);
                    assertThat(added.statusCode()).isEqualTo(201);

                    String activity = reader.readEvent();
                    assertThat(activity)
                            .contains("event:activity")
                            .contains("\"entityType\":\"MEMO_CATEGORY\"")
                            .contains("\"summary\":\"준비물: 메모 카테고리가 추가됐어요\"");
                }
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("조율 방에서는 메모 보드의 조회와 추가가 409 ROOM_TYPE_NOT_SUPPORTED다")
            void rejectsCoordinatedRoom() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, null);

                HttpResponse<String> board = send("GET", boardPath(room), null, owner);
                HttpResponse<String> category = addCategory(room, "준비물", owner);

                assertThat(board.statusCode()).isEqualTo(409);
                assertThat(code(board)).isEqualTo("ROOM_TYPE_NOT_SUPPORTED");
                assertThat(category.statusCode()).isEqualTo(409);
                assertThat(code(category)).isEqualTo("ROOM_TYPE_NOT_SUPPORTED");
            }

            @Test
            @DisplayName("활동 멤버가 아니면 403 FORBIDDEN이고, 로그인하지 않으면 401이다")
            void rejectsNonMemberAndAnonymous() throws Exception {
                Room room = createRoom(login("민수"), "FREE");
                String outsider = login("철수");

                HttpResponse<String> board = send("GET", boardPath(room), null, outsider);
                HttpResponse<String> category = addCategory(room, "준비물", outsider);
                HttpResponse<String> anonymous = send("GET", boardPath(room), null, null);

                assertThat(board.statusCode()).isEqualTo(403);
                assertThat(code(board)).isEqualTo("FORBIDDEN");
                assertThat(category.statusCode()).isEqualTo(403);
                assertThat(code(category)).isEqualTo("FORBIDDEN");
                assertThat(anonymous.statusCode()).isEqualTo(401);
            }

            @Test
            @DisplayName("이름이 비었거나 30자를 넘고, 내용이 비었거나 500자를 넘으면 400 INVALID_INPUT이다")
            void rejectsInvalidInput() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                long categoryId =
                        data(addCategory(room, "준비물", owner)).path("categoryId").longValue();

                assertThat(addCategory(room, " ", owner).statusCode()).isEqualTo(400);
                assertThat(addCategory(room, "가".repeat(31), owner).statusCode()).isEqualTo(400);
                assertThat(addMemo(room, categoryId, "", owner).statusCode()).isEqualTo(400);
                HttpResponse<String> tooLong = addMemo(room, categoryId, "가".repeat(501), owner);
                assertThat(tooLong.statusCode()).isEqualTo(400);
                assertThat(code(tooLong)).isEqualTo("INVALID_INPUT");
            }
        }
    }

    @Nested
    class Update {

        @Nested
        class Success {

            @Test
            @DisplayName("다른 멤버가 만든 메모 카테고리 이름과 메모 내용을 고치면 200과 각 성공 코드를 받는다")
            void updatesOthersCategoryAndMemo() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                String member = login("지영");
                join(room, member);
                long categoryId =
                        data(addCategory(room, "준비물", owner)).path("categoryId").longValue();
                long memoId =
                        data(addMemo(room, categoryId, "여권", owner)).path("memoId").longValue();

                HttpResponse<String> renamed =
                        send(
                                "PATCH",
                                "/api/rooms/" + room.id() + "/memo-categories/" + categoryId,
                                "{\"name\":\"챙길 것\"}",
                                member);
                HttpResponse<String> updated =
                        send(
                                "PATCH",
                                "/api/rooms/" + room.id() + "/memos/" + memoId,
                                "{\"content\":\"여권과 충전기\",\"version\":0}",
                                member);

                assertThat(renamed.statusCode()).isEqualTo(200);
                assertThat(code(renamed)).isEqualTo("MEMO_CATEGORY_UPDATED");
                assertThat(data(renamed).path("name").stringValue()).isEqualTo("챙길 것");
                assertThat(updated.statusCode()).isEqualTo(200);
                assertThat(code(updated)).isEqualTo("MEMO_UPDATED");
                assertThat(data(updated).path("content").stringValue()).isEqualTo("여권과 충전기");
                assertThat(data(updated).path("version").longValue()).isEqualTo(1);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("다른 방의 메모 카테고리와 메모를 가리키면 404 MEMO_CATEGORY_NOT_FOUND, MEMO_NOT_FOUND다")
            void rejectsOtherRoomTargets() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                Room otherRoom = createRoom(owner, "FREE");
                long otherCategory =
                        data(addCategory(otherRoom, "다른 방", owner)).path("categoryId").longValue();
                long otherMemo =
                        data(addMemo(otherRoom, otherCategory, "다른 메모", owner))
                                .path("memoId")
                                .longValue();

                HttpResponse<String> category =
                        send(
                                "PATCH",
                                "/api/rooms/" + room.id() + "/memo-categories/" + otherCategory,
                                "{\"name\":\"바꿈\"}",
                                owner);
                HttpResponse<String> memo =
                        send(
                                "PATCH",
                                "/api/rooms/" + room.id() + "/memos/" + otherMemo,
                                "{\"content\":\"바꿈\",\"version\":0}",
                                owner);

                assertThat(category.statusCode()).isEqualTo(404);
                assertThat(code(category)).isEqualTo("MEMO_CATEGORY_NOT_FOUND");
                assertThat(memo.statusCode()).isEqualTo(404);
                assertThat(code(memo)).isEqualTo("MEMO_NOT_FOUND");
            }

            @Test
            @DisplayName(
                    "두 멤버가 같은 버전을 보고 고치면 나중에 저장한 쪽은 409 MEMO_VERSION_CONFLICT와 지금 버전을 받고 앞사람 글이 남는다")
            void rejectsStaleVersion() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                String member = login("지영");
                join(room, member);
                long categoryId =
                        data(addCategory(room, "준비물", owner)).path("categoryId").longValue();
                JsonNode seen = data(addMemo(room, categoryId, "여권", owner));
                long memoId = seen.path("memoId").longValue();
                long seenVersion = seen.path("version").longValue();
                String path = "/api/rooms/" + room.id() + "/memos/" + memoId;

                HttpResponse<String> first =
                        send(
                                "PATCH",
                                path,
                                "{\"content\":\"여권과 충전기\",\"version\":" + seenVersion + "}",
                                member);
                HttpResponse<String> second =
                        send(
                                "PATCH",
                                path,
                                "{\"content\":\"여권과 우산\",\"version\":" + seenVersion + "}",
                                owner);

                assertThat(first.statusCode()).isEqualTo(200);
                assertThat(second.statusCode()).isEqualTo(409);
                assertThat(code(second)).isEqualTo("MEMO_VERSION_CONFLICT");
                assertThat(data(second).path("memoId").longValue()).isEqualTo(memoId);
                assertThat(data(second).path("currentVersion").longValue()).isEqualTo(1);
                JsonNode onBoard =
                        data(send("GET", boardPath(room), null, owner))
                                .path("categories")
                                .get(0)
                                .path("memos")
                                .get(0);
                assertThat(onBoard.path("content").stringValue()).isEqualTo("여권과 충전기");
                assertThat(onBoard.path("version").longValue()).isEqualTo(1);
            }

            @Test
            @DisplayName("메모를 고칠 때 version을 보내지 않으면 400 INVALID_INPUT이다")
            void rejectsMissingVersion() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                long categoryId =
                        data(addCategory(room, "준비물", owner)).path("categoryId").longValue();
                long memoId =
                        data(addMemo(room, categoryId, "여권", owner)).path("memoId").longValue();

                HttpResponse<String> response =
                        send(
                                "PATCH",
                                "/api/rooms/" + room.id() + "/memos/" + memoId,
                                "{\"content\":\"여권과 충전기\"}",
                                owner);

                assertThat(response.statusCode()).isEqualTo(400);
                assertThat(code(response)).isEqualTo("INVALID_INPUT");
            }
        }
    }

    @Nested
    class Delete {

        @Nested
        class Success {

            @Test
            @DisplayName("메모와 메모 카테고리를 지우면 200과 각 성공 코드를 받고, 메모 카테고리를 지우면 그 안의 메모도 사라진다")
            void deletesMemoAndCategory() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");
                long categoryId =
                        data(addCategory(room, "준비물", owner)).path("categoryId").longValue();
                long memoId =
                        data(addMemo(room, categoryId, "여권", owner)).path("memoId").longValue();
                addMemo(room, categoryId, "충전기", owner);

                HttpResponse<String> deletedMemo =
                        send("DELETE", "/api/rooms/" + room.id() + "/memos/" + memoId, null, owner);
                HttpResponse<String> deletedCategory =
                        send(
                                "DELETE",
                                "/api/rooms/" + room.id() + "/memo-categories/" + categoryId,
                                null,
                                owner);

                assertThat(deletedMemo.statusCode()).isEqualTo(200);
                assertThat(code(deletedMemo)).isEqualTo("MEMO_DELETED");
                assertThat(deletedCategory.statusCode()).isEqualTo(200);
                assertThat(code(deletedCategory)).isEqualTo("MEMO_CATEGORY_DELETED");
                assertThat(
                                data(send("GET", boardPath(room), null, owner))
                                        .path("categories")
                                        .isEmpty())
                        .isTrue();
                JsonNode timeline =
                        data(send("GET", "/api/rooms/" + room.id() + "/change-logs", null, owner))
                                .path("items");
                assertThat(timeline.get(0).path("summary").stringValue())
                        .isEqualTo("준비물: 메모 카테고리가 삭제됐어요");
                assertThat(timeline.get(1).path("summary").stringValue())
                        .isEqualTo("준비물: 메모가 삭제됐어요");
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("없는 메모와 메모 카테고리를 지우면 404 MEMO_NOT_FOUND, MEMO_CATEGORY_NOT_FOUND다")
            void rejectsMissingTargets() throws Exception {
                String owner = login("민수");
                Room room = createRoom(owner, "FREE");

                HttpResponse<String> memo =
                        send("DELETE", "/api/rooms/" + room.id() + "/memos/999999999", null, owner);
                HttpResponse<String> category =
                        send(
                                "DELETE",
                                "/api/rooms/" + room.id() + "/memo-categories/999999999",
                                null,
                                owner);

                assertThat(memo.statusCode()).isEqualTo(404);
                assertThat(code(memo)).isEqualTo("MEMO_NOT_FOUND");
                assertThat(category.statusCode()).isEqualTo(404);
                assertThat(code(category)).isEqualTo("MEMO_CATEGORY_NOT_FOUND");
            }
        }
    }

    private record Room(long id, String inviteCode) {}

    // type이 null이면 방 종류를 보내지 않는다(조율 방)
    private Room createRoom(String cookie, String type) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(5);
        String body =
                "{\"name\":\"여행\",\"destination\":\"부산\",\"startDate\":\""
                        + start
                        + "\",\"endDate\":\""
                        + start.plusDays(2)
                        + "\""
                        + (type == null ? "" : ",\"type\":\"" + type + "\"")
                        + "}";
        HttpResponse<String> response = send("POST", "/api/rooms", body, cookie);
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode data = data(response);
        return new Room(data.path("roomId").longValue(), data.path("inviteCode").stringValue());
    }

    private HttpResponse<String> join(Room room, String cookie) throws Exception {
        return send("POST", "/api/rooms/invites/" + room.inviteCode() + "/join", null, cookie);
    }

    private HttpResponse<String> addCategory(Room room, String name, String cookie)
            throws Exception {
        return send(
                "POST",
                "/api/rooms/" + room.id() + "/memo-categories",
                "{\"name\":\"" + name + "\"}",
                cookie);
    }

    private HttpResponse<String> addMemo(Room room, long categoryId, String content, String cookie)
            throws Exception {
        return send(
                "POST",
                "/api/rooms/" + room.id() + "/memo-categories/" + categoryId + "/memos",
                "{\"content\":\"" + content + "\"}",
                cookie);
    }

    private String boardPath(Room room) {
        return "/api/rooms/" + room.id() + "/memo-board";
    }

    private JsonNode data(HttpResponse<String> response) {
        return objectMapper.readTree(response.body()).path("data");
    }

    private String code(HttpResponse<String> response) {
        return objectMapper.readTree(response.body()).path("code").stringValue();
    }

    private String login(String name) throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        send(
                "POST",
                "/api/auth/signup",
                "{\"email\":\""
                        + email
                        + "\",\"name\":\""
                        + name
                        + "\",\"password\":\""
                        + PASSWORD
                        + "\"}",
                null);
        HttpResponse<String> response =
                send(
                        "POST",
                        "/api/auth/login",
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}",
                        null);
        return response.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("SESSION="))
                .map(value -> value.split(";", 2)[0])
                .findFirst()
                .orElseThrow();
    }

    // body가 null이면 본문 없이 보낸다
    private HttpResponse<String> send(String method, String path, String body, String cookie)
            throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<InputStream> openStream(Room room, String cookie) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(uri("/api/rooms/" + room.id() + "/events"))
                        .header("Accept", "text/event-stream")
                        .header("Cookie", cookie)
                        .GET()
                        .build();
        return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    // 빈 줄로 끝나는 SSE 이벤트 하나씩 읽는다. 5초 안에 오지 않으면 실패한다
    private static class SseReader implements AutoCloseable {

        private final InputStream inputStream;
        private final BufferedReader reader;
        private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

        private SseReader(InputStream inputStream) {
            this.inputStream = inputStream;
            this.reader =
                    new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        }

        private String readEvent() throws Exception {
            CompletableFuture<String> event =
                    CompletableFuture.supplyAsync(
                            () -> {
                                try {
                                    StringBuilder result = new StringBuilder();
                                    String line;
                                    while ((line = reader.readLine()) != null) {
                                        if (line.isEmpty()) {
                                            if (!result.isEmpty()) {
                                                return result.toString();
                                            }
                                        } else {
                                            result.append(line).append('\n');
                                        }
                                    }
                                    throw new IllegalStateException("SSE 연결이 예상보다 일찍 닫혔습니다.");
                                } catch (Exception e) {
                                    throw new IllegalStateException(e);
                                }
                            },
                            executor);
            try {
                return event.get(5, TimeUnit.SECONDS);
            } catch (Exception e) {
                inputStream.close();
                event.cancel(true);
                throw e;
            }
        }

        @Override
        public void close() throws Exception {
            inputStream.close();
            executor.close();
        }
    }
}
