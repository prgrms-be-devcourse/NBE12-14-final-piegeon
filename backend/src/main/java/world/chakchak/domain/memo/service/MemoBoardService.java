package world.chakchak.domain.memo.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.service.ChangeLogService;
import world.chakchak.domain.memo.dto.MemoBoardResponse;
import world.chakchak.domain.memo.dto.MemoCategoryResponse;
import world.chakchak.domain.memo.dto.MemoResponse;
import world.chakchak.domain.memo.dto.MemoVersionConflictData;
import world.chakchak.domain.memo.entity.MemoCategory;
import world.chakchak.domain.memo.entity.MemoItem;
import world.chakchak.domain.memo.errorcode.MemoErrorCode;
import world.chakchak.domain.memo.repository.MemoCategoryRepository;
import world.chakchak.domain.memo.repository.MemoItemRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.errorcode.RoomErrorCode;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;
import world.chakchak.global.error.BusinessException;

/**
 * 메모 보드. 조율 방이 아닌 방에서 설문과 안건 대신 쓴다. (ADR 0002)
 *
 * <p>같은 방의 활동 멤버면 누구나 다른 멤버가 만든 메모 카테고리와 메모도 고치고 지울 수 있다. 쓰기는 일정 보드처럼 방 행을 먼저 잠가 같은 방의 쓰기를 한 줄로
 * 세운다. 그래서 동시에 추가해도 순서값이 겹치지 않는다. 쓰기마다 방 활동 내역에 한 건을 남기고, 커밋 뒤 activity로 방 전원에게 간다(ADR 0001).
 */
@Service
@RequiredArgsConstructor
public class MemoBoardService {

    // 방마다 메모 카테고리 수, 메모 카테고리마다 메모 수
    static final int CATEGORIES_PER_ROOM = 10;
    static final int MEMOS_PER_CATEGORY = 50;

    // 새 순서값은 같은 부모의 마지막 순서값 + 1000이다. 첫 순서값도 1000이다 (일정 블록과 같음)
    static final int SORT_GAP = 1000;

    private final RoomService roomService;
    private final RoomMemberService roomMemberService;
    private final ChangeLogService changeLogService;
    private final MemoCategoryRepository memoCategoryRepository;
    private final MemoItemRepository memoItemRepository;

    /**
     * 메모 보드. 메모 카테고리를 순서대로, 각 메모 카테고리에 그 안의 메모를 순서대로 담는다.
     *
     * <p>읽기만 하므로 방 잠금을 잡지 않는다. 메모 카테고리가 몇 개든 쿼리 수는 같다 (멤버 확인, 메모 카테고리 목록, 메모 목록).
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED
     */
    @Transactional(readOnly = true)
    public MemoBoardResponse getBoard(Long roomId, Long userId) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        requireMemoBoard(me.getRoom());

        // 메모를 메모 카테고리별로 나눈다. 순서값 순으로 가져왔으니 나눈 뒤에도 그 순서 그대로다
        Map<Long, List<MemoResponse>> memosByCategory =
                memoItemRepository.findAllByMemoCategory_Room_IdOrderBySortOrderAsc(roomId).stream()
                        .collect(
                                Collectors.groupingBy(
                                        item -> item.getMemoCategory().getId(),
                                        Collectors.mapping(
                                                MemoResponse::from, Collectors.toList())));

        List<MemoCategoryResponse> categories =
                memoCategoryRepository.findAllByRoom_IdOrderBySortOrderAsc(roomId).stream()
                        .map(category ->
                                MemoCategoryResponse.of(
                                        category,
                                        memosByCategory.getOrDefault(category.getId(), List.of())))
                        .toList();
        return new MemoBoardResponse(categories);
    }

    /**
     * 메모 카테고리를 맨 뒤에 추가한다.
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED, 방에 메모 카테고리가 10개면 MEMO_CATEGORY_LIMIT_EXCEEDED, 이름이 공백뿐이면
     *     INVALID_INPUT
     */
    @Transactional
    public MemoCategoryResponse addCategory(Long roomId, Long userId, String name) {
        RoomMember me = lockBoard(roomId, userId);
        Room room = me.getRoom();
        if (memoCategoryRepository.countByRoom_Id(roomId) >= CATEGORIES_PER_ROOM) {
            throw new BusinessException(MemoErrorCode.MEMO_CATEGORY_LIMIT_EXCEEDED);
        }
        // 방을 잠근 뒤에 계산하므로 같은 방에서 동시에 추가해도 순서값이 겹치지 않는다
        int sortOrder =
                memoCategoryRepository
                        .findTopByRoom_IdOrderBySortOrderDesc(roomId)
                        .map(last -> last.getSortOrder() + SORT_GAP)
                        .orElse(SORT_GAP);

        MemoCategory category =
                memoCategoryRepository.saveAndFlush(MemoCategory.create(room, name, sortOrder, me));

        // 예: "준비물: 메모 카테고리가 추가됐어요"
        record(
                me,
                EntityType.MEMO_CATEGORY,
                category.getId(),
                ActionStatus.CREATE,
                category.getName() + ": 메모 카테고리가 추가됐어요");
        return MemoCategoryResponse.of(category, List.of());
    }

    /**
     * 메모 카테고리의 이름을 바꾼다. 다른 멤버가 만든 메모 카테고리도 바꿀 수 있다.
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED, 없거나 다른 방의 메모 카테고리면 MEMO_CATEGORY_NOT_FOUND, 이름이 공백뿐이면
     *     INVALID_INPUT
     */
    @Transactional
    public MemoCategoryResponse renameCategory(
            Long roomId, Long categoryId, Long userId, String name) {
        RoomMember me = lockBoard(roomId, userId);
        MemoCategory category = getCategoryInRoom(roomId, categoryId);
        String before = category.getName();

        category.rename(name);
        // 같은 이름으로 다시 저장하면 바뀐 것이 없으니 새 소식을 남기지 않는다 (일정 블록 수정과 같은 규칙)
        if (before.equals(category.getName())) {
            return MemoCategoryResponse.of(category, memosOf(category));
        }
        memoCategoryRepository.flush();

        // 예: "준비물 → 챙길 것: 메모 카테고리 이름이 바뀌었어요"
        record(
                me,
                EntityType.MEMO_CATEGORY,
                category.getId(),
                ActionStatus.UPDATE,
                before + " → " + category.getName() + ": 메모 카테고리 이름이 바뀌었어요");
        return MemoCategoryResponse.of(category, memosOf(category));
    }

    /**
     * 메모 카테고리를 지운다. 그 안의 메모도 함께 지운다.
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED, 없거나 다른 방의 메모 카테고리면 MEMO_CATEGORY_NOT_FOUND
     */
    @Transactional
    public void deleteCategory(Long roomId, Long categoryId, Long userId) {
        RoomMember me = lockBoard(roomId, userId);
        MemoCategory category = getCategoryInRoom(roomId, categoryId);

        // 메모가 메모 카테고리를 가리키고 있어서 메모부터 지워야 외래 키에 걸리지 않는다
        memoItemRepository.deleteAllByMemoCategoryId(category.getId());
        memoCategoryRepository.delete(category);

        // 예: "준비물: 메모 카테고리가 삭제됐어요"
        record(
                me,
                EntityType.MEMO_CATEGORY,
                category.getId(),
                ActionStatus.DELETE,
                category.getName() + ": 메모 카테고리가 삭제됐어요");
    }

    /**
     * 메모 카테고리의 맨 뒤에 메모를 추가한다.
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED, 없거나 다른 방의 메모 카테고리면 MEMO_CATEGORY_NOT_FOUND, 메모 카테고리에 메모가 50개면
     *     MEMO_LIMIT_EXCEEDED, 내용이 공백뿐이면 INVALID_INPUT
     */
    @Transactional
    public MemoResponse addMemo(Long roomId, Long categoryId, Long userId, String content) {
        RoomMember me = lockBoard(roomId, userId);
        MemoCategory category = getCategoryInRoom(roomId, categoryId);
        if (memoItemRepository.countByMemoCategory_Id(category.getId()) >= MEMOS_PER_CATEGORY) {
            throw new BusinessException(MemoErrorCode.MEMO_LIMIT_EXCEEDED);
        }
        // 방을 잠근 뒤에 계산하므로 같은 메모 카테고리에 동시에 추가해도 순서값이 겹치지 않는다
        int sortOrder =
                memoItemRepository
                        .findTopByMemoCategory_IdOrderBySortOrderDesc(category.getId())
                        .map(last -> last.getSortOrder() + SORT_GAP)
                        .orElse(SORT_GAP);

        MemoItem item =
                memoItemRepository.saveAndFlush(MemoItem.create(category, content, sortOrder, me));

        // 예: "준비물: 메모가 추가됐어요". 메모는 길 수 있어서 내용은 넣지 않는다
        record(
                me,
                EntityType.MEMO,
                item.getId(),
                ActionStatus.CREATE,
                category.getName() + ": 메모가 추가됐어요");
        return MemoResponse.from(item);
    }

    /**
     * 메모의 내용을 바꾼다. 다른 멤버가 쓴 메모도 바꿀 수 있다.
     *
     * <p>방 잠금은 동시에 도착한 요청을 한 줄로 세울 뿐이라, A가 고치는 사이 B가 먼저 저장하면 A가 B의 글을 모르고 덮어쓴다. 그래서 요청의 version(고치기
     * 시작할 때 본 버전)을 지금 버전과 비교한다.
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED, 없거나 다른 방의 메모면 MEMO_NOT_FOUND, 버전이 다르면 MEMO_VERSION_CONFLICT, 내용이
     *     공백뿐이면 INVALID_INPUT
     */
    @Transactional
    public MemoResponse updateMemo(
            Long roomId, Long memoId, Long userId, String content, long version) {
        RoomMember me = lockBoard(roomId, userId);
        MemoItem item = getMemoInRoom(roomId, memoId);
        checkVersion(item, version);

        // 같은 내용으로 다시 저장하면 바뀐 것이 없으니 버전도 그대로 두고 새 소식도 남기지 않는다
        if (!item.changeContent(content)) {
            return MemoResponse.from(item);
        }
        // 응답의 modifiedAt이 바뀐 시각이 되도록 먼저 반영한다
        memoItemRepository.flush();

        // 예: "준비물: 메모가 수정됐어요"
        record(
                me,
                EntityType.MEMO,
                item.getId(),
                ActionStatus.UPDATE,
                item.getMemoCategory().getName() + ": 메모가 수정됐어요");
        return MemoResponse.from(item);
    }

    /**
     * 메모를 지운다. 다른 멤버가 쓴 메모도 지울 수 있다.
     *
     * @throws BusinessException 방이 없으면 ROOM_NOT_FOUND, 활동 멤버가 아니면 FORBIDDEN, 조율 방이면
     *     ROOM_TYPE_NOT_SUPPORTED, 없거나 다른 방의 메모면 MEMO_NOT_FOUND
     */
    @Transactional
    public void deleteMemo(Long roomId, Long memoId, Long userId) {
        RoomMember me = lockBoard(roomId, userId);
        MemoItem item = getMemoInRoom(roomId, memoId);
        String categoryName = item.getMemoCategory().getName();

        memoItemRepository.delete(item);

        // 예: "준비물: 메모가 삭제됐어요"
        record(
                me,
                EntityType.MEMO,
                item.getId(),
                ActionStatus.DELETE,
                categoryName + ": 메모가 삭제됐어요");
    }

    // 잠금 → 멤버 확인 → 방 종류 확인 (명세 1-4). 방이 없으면 getForUpdate가 ROOM_NOT_FOUND를 던진다
    private RoomMember lockBoard(Long roomId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        requireMemoBoard(room);
        return me;
    }

    // 메모 보드는 조율 방이 아닌 방에만 있다. 조율 방은 설문과 안건을 쓴다
    private void requireMemoBoard(Room room) {
        if (room.isCoordinated()) {
            throw new BusinessException(RoomErrorCode.ROOM_TYPE_NOT_SUPPORTED);
        }
    }

    private MemoCategory getCategoryInRoom(Long roomId, Long categoryId) {
        return memoCategoryRepository
                .findByIdAndRoom_Id(categoryId, roomId)
                .orElseThrow(() -> new BusinessException(MemoErrorCode.MEMO_CATEGORY_NOT_FOUND));
    }

    private MemoItem getMemoInRoom(Long roomId, Long memoId) {
        return memoItemRepository
                .findByIdAndMemoCategory_Room_Id(memoId, roomId)
                .orElseThrow(() -> new BusinessException(MemoErrorCode.MEMO_NOT_FOUND));
    }

    // 요청이 본 버전이 낡았으면, 프론트가 다시 불러올 수 있게 지금 버전을 같이 알려 준다
    private void checkVersion(MemoItem item, long version) {
        if (!item.isSameVersion(version)) {
            throw new BusinessException(
                    MemoErrorCode.MEMO_VERSION_CONFLICT,
                    new MemoVersionConflictData(item.getId(), item.getVersion()));
        }
    }

    private List<MemoResponse> memosOf(MemoCategory category) {
        return memoItemRepository
                .findAllByMemoCategory_IdOrderBySortOrderAsc(category.getId())
                .stream()
                .map(MemoResponse::from)
                .toList();
    }

    private void record(
            RoomMember me,
            EntityType entityType,
            Long entityId,
            ActionStatus actionStatus,
            String summary) {
        changeLogService.record(
                me.getRoom(),
                me,
                entityType,
                entityId,
                EventKind.MEMO_BOARD_CHANGED,
                actionStatus,
                summary);
    }
}
