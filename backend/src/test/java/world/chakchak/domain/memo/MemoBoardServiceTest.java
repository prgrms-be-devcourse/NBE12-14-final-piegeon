package world.chakchak.domain.memo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.memo.dto.MemoBoardResponse;
import world.chakchak.domain.memo.dto.MemoCategoryResponse;
import world.chakchak.domain.memo.dto.MemoResponse;
import world.chakchak.domain.memo.dto.MemoVersionConflictData;
import world.chakchak.domain.memo.errorcode.MemoErrorCode;
import world.chakchak.domain.memo.service.MemoBoardService;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.errorcode.RoomErrorCode;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.repository.UserRepository;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;
import world.chakchak.global.error.ErrorCode;

/** 메모 보드 서비스를 실제 MySQL에서 확인한다. 방 잠금으로 순서값이 겹치지 않는 것, 한도, 방 활동 내역 기록을 함께 본다. */
@IntegrationTest
@RecordApplicationEvents
class MemoBoardServiceTest {

    private static final long WAIT_SECONDS = 10;

    @Autowired private MemoBoardService memoBoardService;
    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomMemberRepository roomMemberRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private Clock clock;
    @Autowired private ApplicationEvents applicationEvents;

    @Nested
    class Read {

        @Nested
        class Success {

            @Test
            @DisplayName("메모 보드는 메모 카테고리를 만든 순서대로, 그 안의 메모를 쓴 순서대로 돌려준다")
            void returnsCategoriesAndMemosInOrder() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                MemoCategoryResponse supplies = addCategory(minsu, "준비물");
                MemoCategoryResponse budget = addCategory(jiyoung, "예산");
                addMemo(minsu, supplies.categoryId(), "여권");
                addMemo(jiyoung, budget.categoryId(), "1인 30만 원");
                addMemo(jiyoung, supplies.categoryId(), "충전기");

                MemoBoardResponse board = getBoard(jiyoung);

                assertThat(board.categories())
                        .extracting(MemoCategoryResponse::name)
                        .containsExactly("준비물", "예산");
                MemoCategoryResponse first = board.categories().get(0);
                assertThat(first.createdBy().name()).isEqualTo("민수");
                assertThat(first.memos())
                        .extracting(MemoResponse::content)
                        .containsExactly("여권", "충전기");
                assertThat(first.memos())
                        .extracting(memo -> memo.writtenBy().name())
                        .containsExactly("민수", "지영");
                assertThat(board.categories().get(1).memos())
                        .extracting(MemoResponse::content)
                        .containsExactly("1인 30만 원");
            }

            @Test
            @DisplayName("메모 보드는 다른 방의 메모 카테고리와 메모를 섞지 않는다")
            void excludesOtherRooms() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember other = saveMember(saveRoom(RoomType.FREE), "철수");
                addMemo(other, addCategory(other, "다른 방").categoryId(), "다른 메모");

                assertThat(getBoard(minsu).categories()).isEmpty();
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("조율 방에서 메모 보드를 열면 ROOM_TYPE_NOT_SUPPORTED다")
            void rejectsCoordinatedRoom() {
                RoomMember minsu = saveMember(saveRoom(RoomType.COORDINATED), "민수");

                assertError(() -> getBoard(minsu), RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
            }

            @Test
            @DisplayName("활동 멤버가 아니면 FORBIDDEN이다")
            void rejectsNonMember() {
                Room room = saveRoom(RoomType.FREE);
                RoomMember outsider = saveMember(saveRoom(RoomType.FREE), "철수");

                assertError(
                        () -> memoBoardService.getBoard(room.getId(), outsider.getUser().getId()),
                        CommonErrorCode.FORBIDDEN);
            }
        }
    }

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("새 순서값은 같은 부모의 마지막 순서값 + 1000이다")
            void assignsSortOrderAfterLast() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                long first = addCategory(minsu, "준비물").categoryId();
                long second = addCategory(minsu, "예산").categoryId();
                long memo1 = addMemo(minsu, first, "여권").memoId();
                long memo2 = addMemo(minsu, first, "충전기").memoId();
                long otherCategoryMemo = addMemo(minsu, second, "숙소비").memoId();

                assertThat(categorySortOrder(first)).isEqualTo(1000);
                assertThat(categorySortOrder(second)).isEqualTo(2000);
                assertThat(memoSortOrder(memo1)).isEqualTo(1000);
                assertThat(memoSortOrder(memo2)).isEqualTo(2000);
                assertThat(memoSortOrder(otherCategoryMemo)).isEqualTo(1000);
            }

            @Test
            @DisplayName("같은 방에서 동시에 메모 카테고리와 메모를 추가해도 방을 잠근 뒤 계산해서 순서값이 겹치지 않는다")
            void addsConcurrentlyWithoutSortOrderCollision() throws Exception {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                long categoryId = addCategory(minsu, "준비물").categoryId();

                List<MemoCategoryResponse> categories =
                        runTogether(
                                () -> addCategory(minsu, "예산"), () -> addCategory(jiyoung, "숙소"));
                List<MemoResponse> memos =
                        runTogether(
                                () -> addMemo(minsu, categoryId, "여권"),
                                () -> addMemo(jiyoung, categoryId, "충전기"));

                assertThat(
                                categories.stream()
                                        .map(category -> categorySortOrder(category.categoryId())))
                        .containsExactlyInAnyOrder(2000, 3000);
                assertThat(memos.stream().map(memo -> memoSortOrder(memo.memoId())))
                        .containsExactlyInAnyOrder(1000, 2000);
            }

            @Test
            @DisplayName("추가하면 방 활동 내역에 한 건이 남고 activity 소식이 나간다")
            void recordsActivityOnCreate() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");

                long categoryId = addCategory(minsu, "준비물").categoryId();
                long memoId = addMemo(minsu, categoryId, "여권").memoId();

                assertThat(memoLogs(minsu.getRoom()))
                        .containsExactly(
                                "MEMO_CATEGORY:" + categoryId + ":CREATE:준비물: 메모 카테고리가 추가됐어요",
                                "MEMO:" + memoId + ":CREATE:준비물: 메모가 추가됐어요");
                assertThat(activityEvents(minsu.getRoom())).hasSize(2);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("방에 메모 카테고리가 10개면 MEMO_CATEGORY_LIMIT_EXCEEDED이고 더 생기지 않는다")
            void rejectsCategoryOverLimit() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                for (int i = 1; i <= 10; i++) {
                    addCategory(minsu, "카테고리 " + i);
                }

                assertError(
                        () -> addCategory(minsu, "열한 번째"),
                        MemoErrorCode.MEMO_CATEGORY_LIMIT_EXCEEDED);
                assertThat(getBoard(minsu).categories()).hasSize(10);
            }

            @Test
            @DisplayName("메모 카테고리에 메모가 50개면 MEMO_LIMIT_EXCEEDED이고, 다른 메모 카테고리에는 추가할 수 있다")
            void rejectsMemoOverLimit() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                long full = addCategory(minsu, "준비물").categoryId();
                long other = addCategory(minsu, "예산").categoryId();
                for (int i = 1; i <= 50; i++) {
                    addMemo(minsu, full, "메모 " + i);
                }

                assertError(() -> addMemo(minsu, full, "51번째"), MemoErrorCode.MEMO_LIMIT_EXCEEDED);
                assertThat(addMemo(minsu, other, "숙소비").content()).isEqualTo("숙소비");
                assertThat(getBoard(minsu).categories().get(0).memos()).hasSize(50);
            }

            @Test
            @DisplayName("조율 방에서 추가하면 ROOM_TYPE_NOT_SUPPORTED이고 아무것도 남지 않는다")
            void rejectsCoordinatedRoom() {
                RoomMember minsu = saveMember(saveRoom(RoomType.COORDINATED), "민수");

                assertError(() -> addCategory(minsu, "준비물"), RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
                assertThat(categoryCount(minsu.getRoom())).isZero();
                assertThat(memoLogs(minsu.getRoom())).isEmpty();
            }

            @Test
            @DisplayName("다른 방의 메모 카테고리에 메모를 추가하면 MEMO_CATEGORY_NOT_FOUND다")
            void rejectsCategoryOfOtherRoom() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember other = saveMember(saveRoom(RoomType.FREE), "철수");
                long otherCategory = addCategory(other, "다른 방").categoryId();

                assertError(
                        () -> addMemo(minsu, otherCategory, "여권"),
                        MemoErrorCode.MEMO_CATEGORY_NOT_FOUND);
            }

            @Test
            @DisplayName("방을 나간 멤버가 추가하면 FORBIDDEN이다")
            void rejectsDepartedMember() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                jdbcTemplate.update(
                        "update plan_room_member set left_at = ? where id = ?",
                        LocalDateTime.now(clock),
                        minsu.getId());

                assertError(() -> addCategory(minsu, "준비물"), CommonErrorCode.FORBIDDEN);
            }
        }
    }

    @Nested
    class Update {

        @Nested
        class Success {

            @Test
            @DisplayName("같은 방의 활동 멤버면 다른 멤버가 만든 메모 카테고리와 메모도 고칠 수 있다")
            void updatesOthersCategoryAndMemo() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                long memoId = addMemo(minsu, categoryId, "여권").memoId();

                MemoCategoryResponse renamed =
                        memoBoardService.renameCategory(
                                roomId(jiyoung), categoryId, userId(jiyoung), " 챙길 것 ");
                MemoResponse updated =
                        memoBoardService.updateMemo(
                                roomId(jiyoung), memoId, userId(jiyoung), "여권과 충전기", 0);

                assertThat(renamed.name()).isEqualTo("챙길 것");
                assertThat(renamed.createdBy().name()).isEqualTo("민수");
                // 이름을 고친 응답에는 그 순간의 메모가 함께 온다
                assertThat(renamed.memos()).extracting(MemoResponse::content).containsExactly("여권");
                assertThat(updated.content()).isEqualTo("여권과 충전기");
                assertThat(updated.writtenBy().name()).isEqualTo("민수");
                MemoCategoryResponse onBoard = getBoard(minsu).categories().getFirst();
                assertThat(onBoard.name()).isEqualTo("챙길 것");
                assertThat(onBoard.memos().getFirst().content()).isEqualTo("여권과 충전기");
                assertThat(memoLogs(minsu.getRoom()))
                        .endsWith(
                                "MEMO_CATEGORY:"
                                        + categoryId
                                        + ":UPDATE:준비물 → 챙길 것: 메모 카테고리 이름이 바뀌었어요",
                                "MEMO:" + memoId + ":UPDATE:챙길 것: 메모가 수정됐어요");
            }

            @Test
            @DisplayName("본 버전이 지금 버전과 같으면 고칠 수 있고, 고칠 때마다 버전이 1 오른다")
            void updatesWithSameVersion() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                MemoResponse added = addMemo(minsu, categoryId, "여권");

                MemoResponse first =
                        memoBoardService.updateMemo(
                                roomId(minsu),
                                added.memoId(),
                                userId(minsu),
                                "여권과 충전기",
                                added.version());
                MemoResponse second =
                        memoBoardService.updateMemo(
                                roomId(minsu),
                                added.memoId(),
                                userId(minsu),
                                "여권, 충전기, 우산",
                                first.version());

                assertThat(added.version()).isZero();
                assertThat(first.version()).isEqualTo(1);
                assertThat(second.version()).isEqualTo(2);
                assertThat(getBoard(minsu).categories().getFirst().memos().getFirst().version())
                        .isEqualTo(2);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("다른 방의 메모 카테고리나 메모를 고치면 MEMO_CATEGORY_NOT_FOUND, MEMO_NOT_FOUND이고 그대로다")
            void rejectsOtherRoomTargets() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember other = saveMember(saveRoom(RoomType.FREE), "철수");
                long otherCategory = addCategory(other, "다른 방").categoryId();
                long otherMemo = addMemo(other, otherCategory, "다른 메모").memoId();

                assertError(
                        () ->
                                memoBoardService.renameCategory(
                                        roomId(minsu), otherCategory, userId(minsu), "바꿈"),
                        MemoErrorCode.MEMO_CATEGORY_NOT_FOUND);
                assertError(
                        () ->
                                memoBoardService.updateMemo(
                                        roomId(minsu), otherMemo, userId(minsu), "바꿈", 0),
                        MemoErrorCode.MEMO_NOT_FOUND);
                MemoCategoryResponse untouched = getBoard(other).categories().getFirst();
                assertThat(untouched.name()).isEqualTo("다른 방");
                assertThat(untouched.memos().getFirst().content()).isEqualTo("다른 메모");
            }

            @Test
            @DisplayName("고치기 시작한 뒤 다른 멤버가 먼저 고쳤으면 MEMO_VERSION_CONFLICT와 지금 버전을 주고 앞사람 글은 그대로다")
            void rejectsStaleVersion() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                MemoResponse seen = addMemo(minsu, categoryId, "여권");
                // 둘 다 버전 0을 보고 고치기 시작했는데 지영이 먼저 저장했다
                memoBoardService.updateMemo(
                        roomId(jiyoung), seen.memoId(), userId(jiyoung), "여권과 충전기", seen.version());

                assertThatThrownBy(() ->
                                memoBoardService.updateMemo(
                                        roomId(minsu),
                                        seen.memoId(),
                                        userId(minsu),
                                        "여권과 우산",
                                        seen.version()))
                        .isInstanceOfSatisfying(
                                BusinessException.class,
                                e -> {
                                    assertThat(e.getErrorCode())
                                            .isEqualTo(MemoErrorCode.MEMO_VERSION_CONFLICT);
                                    assertThat(e.getData())
                                            .isEqualTo(
                                                    new MemoVersionConflictData(seen.memoId(), 1));
                                });
                MemoResponse onBoard = getBoard(minsu).categories().getFirst().memos().getFirst();
                assertThat(onBoard.content()).isEqualTo("여권과 충전기");
                assertThat(onBoard.version()).isEqualTo(1);
                assertThat(memoLogs(minsu.getRoom()))
                        .filteredOn(log -> log.contains(":UPDATE:"))
                        .hasSize(1);
            }

            @Test
            @DisplayName("두 멤버가 같은 버전을 보고 동시에 고치면 한 명만 저장되고 다른 한 명은 MEMO_VERSION_CONFLICT다")
            void allowsOnlyOneOfConcurrentUpdates() throws Exception {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                MemoResponse seen = addMemo(minsu, categoryId, "여권");

                List<Object> results =
                        runTogether(
                                () -> updateOrError(minsu, seen, "여권과 우산"),
                                () -> updateOrError(jiyoung, seen, "여권과 충전기"));

                assertThat(results)
                        .filteredOn(MemoErrorCode.MEMO_VERSION_CONFLICT::equals)
                        .hasSize(1);
                MemoResponse saved =
                        results.stream()
                                .filter(MemoResponse.class::isInstance)
                                .map(MemoResponse.class::cast)
                                .findFirst()
                                .orElseThrow();
                MemoResponse onBoard = getBoard(minsu).categories().getFirst().memos().getFirst();
                assertThat(onBoard.content()).isEqualTo(saved.content());
                assertThat(onBoard.version()).isEqualTo(1);
            }

            @Test
            @DisplayName("공백(전각 공백)뿐인 이름이나 내용으로 고치면 INVALID_INPUT이고 기록이 남지 않는다")
            void rejectsBlankValues() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                long memoId = addMemo(minsu, categoryId, "여권").memoId();

                assertError(
                        () ->
                                memoBoardService.renameCategory(
                                        roomId(minsu), categoryId, userId(minsu), "　"),
                        CommonErrorCode.INVALID_INPUT);
                assertError(
                        () ->
                                memoBoardService.updateMemo(
                                        roomId(minsu), memoId, userId(minsu), "　", 0),
                        CommonErrorCode.INVALID_INPUT);
                assertThat(memoLogs(minsu.getRoom())).hasSize(2);
            }

            @Test
            @DisplayName("같은 이름이나 같은 내용(앞뒤 공백만 다른 값 포함)으로 고치면 바뀐 것이 없어 기록과 소식을 남기지 않는다")
            void skipsLogWhenNothingChanged() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                long memoId = addMemo(minsu, categoryId, "여권").memoId();
                long eventsBefore = activityEvents(minsu.getRoom()).size();

                MemoCategoryResponse renamed =
                        memoBoardService.renameCategory(
                                roomId(minsu), categoryId, userId(minsu), " 준비물 ");
                MemoResponse updated =
                        memoBoardService.updateMemo(roomId(minsu), memoId, userId(minsu), "여권 ", 0);

                assertThat(renamed.name()).isEqualTo("준비물");
                assertThat(updated.content()).isEqualTo("여권");
                // 바뀐 것이 없으니 버전도 그대로다. 같은 메모를 고치던 다른 멤버가 쓸데없이 충돌을 맞지 않는다
                assertThat(updated.version()).isZero();
                assertThat(memoLogs(minsu.getRoom())).hasSize(2);
                assertThat(activityEvents(minsu.getRoom())).hasSize((int) eventsBefore);
            }
        }
    }

    @Nested
    class Delete {

        @Nested
        class Success {

            @Test
            @DisplayName("메모 카테고리를 지우면 그 안의 메모도 지워지고 다른 메모 카테고리는 그대로다")
            void deletesCategoryWithMemos() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                long supplies = addCategory(minsu, "준비물").categoryId();
                long budget = addCategory(minsu, "예산").categoryId();
                addMemo(minsu, supplies, "여권");
                addMemo(minsu, supplies, "충전기");
                addMemo(minsu, budget, "숙소비");

                memoBoardService.deleteCategory(roomId(jiyoung), supplies, userId(jiyoung));

                assertThat(
                                jdbcTemplate.queryForObject(
                                        "select count(*) from memo_item where memo_category_id = ?",
                                        Long.class,
                                        supplies))
                        .isZero();
                MemoBoardResponse board = getBoard(minsu);
                assertThat(board.categories())
                        .extracting(MemoCategoryResponse::name)
                        .containsExactly("예산");
                assertThat(board.categories().getFirst().memos()).hasSize(1);
                assertThat(memoLogs(minsu.getRoom()))
                        .last()
                        .isEqualTo("MEMO_CATEGORY:" + supplies + ":DELETE:준비물: 메모 카테고리가 삭제됐어요");
            }

            @Test
            @DisplayName("다른 멤버가 쓴 메모를 지울 수 있고 방 활동 내역에 한 건이 남는다")
            void deletesOthersMemo() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember jiyoung = saveMember(minsu.getRoom(), "지영");
                long categoryId = addCategory(minsu, "준비물").categoryId();
                long memoId = addMemo(minsu, categoryId, "여권").memoId();
                applicationEvents.clear();

                memoBoardService.deleteMemo(roomId(jiyoung), memoId, userId(jiyoung));

                assertThat(getBoard(minsu).categories().getFirst().memos()).isEmpty();
                assertThat(memoLogs(minsu.getRoom()))
                        .last()
                        .isEqualTo("MEMO:" + memoId + ":DELETE:준비물: 메모가 삭제됐어요");
                assertThat(activityEvents(minsu.getRoom())).hasSize(1);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("다른 방의 메모 카테고리나 메모를 지우면 MEMO_CATEGORY_NOT_FOUND, MEMO_NOT_FOUND이고 남아 있다")
            void rejectsOtherRoomTargets() {
                RoomMember minsu = saveMember(saveRoom(RoomType.FREE), "민수");
                RoomMember other = saveMember(saveRoom(RoomType.FREE), "철수");
                long otherCategory = addCategory(other, "다른 방").categoryId();
                long otherMemo = addMemo(other, otherCategory, "다른 메모").memoId();

                assertError(
                        () ->
                                memoBoardService.deleteCategory(
                                        roomId(minsu), otherCategory, userId(minsu)),
                        MemoErrorCode.MEMO_CATEGORY_NOT_FOUND);
                assertError(
                        () -> memoBoardService.deleteMemo(roomId(minsu), otherMemo, userId(minsu)),
                        MemoErrorCode.MEMO_NOT_FOUND);
                assertThat(getBoard(other).categories().getFirst().memos()).hasSize(1);
            }

            @Test
            @DisplayName("조율 방에서 지우기를 요청하면 ROOM_TYPE_NOT_SUPPORTED다")
            void rejectsCoordinatedRoom() {
                RoomMember minsu = saveMember(saveRoom(RoomType.COORDINATED), "민수");

                assertError(
                        () -> memoBoardService.deleteMemo(roomId(minsu), 1L, userId(minsu)),
                        RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
                assertError(
                        () -> memoBoardService.deleteCategory(roomId(minsu), 1L, userId(minsu)),
                        RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
            }
        }
    }

    // 두 작업을 동시에 시작해서 둘 다 끝날 때까지 기다린다
    @SafeVarargs
    private <T> List<T> runTogether(Callable<T>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures =
                    java.util.Arrays.stream(tasks)
                            .map(task ->
                                    pool.submit(() -> {
                                        start.await();
                                        return task.call();
                                    }))
                            .toList();
            start.countDown();
            List<T> results = new java.util.ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    // 메모를 고친다. 성공하면 응답, 실패하면 에러 코드를 돌려준다
    private Object updateOrError(RoomMember member, MemoResponse seen, String content) {
        try {
            return memoBoardService.updateMemo(
                    roomId(member), seen.memoId(), userId(member), content, seen.version());
        } catch (BusinessException e) {
            return e.getErrorCode();
        }
    }

    private void assertError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    private MemoBoardResponse getBoard(RoomMember member) {
        return memoBoardService.getBoard(roomId(member), userId(member));
    }

    private MemoCategoryResponse addCategory(RoomMember member, String name) {
        return memoBoardService.addCategory(roomId(member), userId(member), name);
    }

    private MemoResponse addMemo(RoomMember member, long categoryId, String content) {
        return memoBoardService.addMemo(roomId(member), categoryId, userId(member), content);
    }

    private int categorySortOrder(long categoryId) {
        return jdbcTemplate.queryForObject(
                "select sort_order from memo_category where id = ?", Integer.class, categoryId);
    }

    private int memoSortOrder(long memoId) {
        return jdbcTemplate.queryForObject(
                "select sort_order from memo_item where id = ?", Integer.class, memoId);
    }

    private long categoryCount(Room room) {
        return jdbcTemplate.queryForObject(
                "select count(*) from memo_category where plan_room_id = ?",
                Long.class,
                room.getId());
    }

    // 이 방의 메모 보드 기록. "대상 종류:대상 id:행위:문구", 남긴 순서대로
    private List<String> memoLogs(Room room) {
        return jdbcTemplate.queryForList(
                "select concat(entity_type, ':', entity_id, ':', action_status, ':', summary)"
                        + " from change_log where plan_room_id = ? and event_kind = 'MEMO_BOARD_CHANGED'"
                        + " order by id",
                String.class,
                room.getId());
    }

    private List<RoomEvent> activityEvents(Room room) {
        return applicationEvents.stream(RoomEvent.class)
                .filter(event -> event.roomId().equals(room.getId()))
                .filter(event -> "activity".equals(event.name()))
                .toList();
    }

    private Long roomId(RoomMember member) {
        return member.getRoom().getId();
    }

    private Long userId(RoomMember member) {
        return member.getUser().getId();
    }

    private Room saveRoom(RoomType type) {
        LocalDate start = LocalDate.now(clock).plusDays(10);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Room room =
                type == RoomType.COORDINATED
                        ? Room.create(
                                "여행 " + suffix,
                                "부산",
                                start,
                                start.plusDays(2),
                                suffix,
                                RoomStatus.PLANNING,
                                clock)
                        : Room.create(
                                "여행 " + suffix,
                                "부산",
                                start,
                                start.plusDays(2),
                                suffix,
                                type,
                                clock);
        return roomRepository.saveAndFlush(room);
    }

    private RoomMember saveMember(Room room, String name) {
        User user =
                userRepository.saveAndFlush(
                        User.create(UUID.randomUUID() + "@example.com", name, "hashed-password"));
        return roomMemberRepository.saveAndFlush(RoomMember.create(room, user, clock));
    }
}
