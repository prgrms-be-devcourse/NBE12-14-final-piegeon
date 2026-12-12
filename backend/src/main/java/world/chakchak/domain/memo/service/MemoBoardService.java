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

@Service
@RequiredArgsConstructor
public class MemoBoardService {

    static final int CATEGORIES_PER_ROOM = 10;
    static final int MEMOS_PER_CATEGORY = 50;
    static final int SORT_GAP = 1000;

    private final RoomService roomService;
    private final RoomMemberService roomMemberService;
    private final ChangeLogService changeLogService;
    private final MemoCategoryRepository memoCategoryRepository;
    private final MemoItemRepository memoItemRepository;

    @Transactional(readOnly = true)
    public MemoBoardResponse getBoard(Long roomId, Long userId) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        requireMemoBoard(me.getRoom());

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

    @Transactional
    public MemoCategoryResponse addCategory(Long roomId, Long userId, String name) {
        RoomMember me = lockBoard(roomId, userId);
        Room room = me.getRoom();
        if (memoCategoryRepository.countByRoom_Id(roomId) >= CATEGORIES_PER_ROOM) {
            throw new BusinessException(MemoErrorCode.MEMO_CATEGORY_LIMIT_EXCEEDED);
        }
        int sortOrder = nextCategorySortOrder(roomId);

        MemoCategory category =
                memoCategoryRepository.saveAndFlush(MemoCategory.create(room, name, sortOrder, me));

        record(
                me,
                EntityType.MEMO_CATEGORY,
                category.getId(),
                ActionStatus.CREATE,
                category.getName() + ": 메모 카테고리가 추가됐어요");
        return MemoCategoryResponse.of(category, List.of());
    }

    @Transactional
    public MemoCategoryResponse renameCategory(
            Long roomId, Long categoryId, Long userId, String name) {
        RoomMember me = lockBoard(roomId, userId);
        MemoCategory category = getCategoryInRoom(roomId, categoryId);
        String before = category.getName();

        category.rename(name);
        if (before.equals(category.getName())) {
            return MemoCategoryResponse.of(category, memosOf(category));
        }
        memoCategoryRepository.flush();

        record(
                me,
                EntityType.MEMO_CATEGORY,
                category.getId(),
                ActionStatus.UPDATE,
                before + " → " + category.getName() + ": 메모 카테고리 이름이 바뀌었어요");
        return MemoCategoryResponse.of(category, memosOf(category));
    }

    @Transactional
    public void deleteCategory(Long roomId, Long categoryId, Long userId) {
        RoomMember me = lockBoard(roomId, userId);
        MemoCategory category = getCategoryInRoom(roomId, categoryId);

        // 메모가 카테고리를 참조하는 외래 키 때문에 메모를 먼저 지워야 한다.
        memoItemRepository.deleteAllByMemoCategoryId(category.getId());
        memoCategoryRepository.delete(category);

        record(
                me,
                EntityType.MEMO_CATEGORY,
                category.getId(),
                ActionStatus.DELETE,
                category.getName() + ": 메모 카테고리가 삭제됐어요");
    }

    @Transactional
    public MemoResponse addMemo(Long roomId, Long categoryId, Long userId, String content) {
        RoomMember me = lockBoard(roomId, userId);
        MemoCategory category = getCategoryInRoom(roomId, categoryId);
        if (memoItemRepository.countByMemoCategory_Id(category.getId()) >= MEMOS_PER_CATEGORY) {
            throw new BusinessException(MemoErrorCode.MEMO_LIMIT_EXCEEDED);
        }
        int sortOrder = nextMemoSortOrder(category.getId());

        MemoItem item =
                memoItemRepository.saveAndFlush(MemoItem.create(category, content, sortOrder, me));

        record(
                me,
                EntityType.MEMO,
                item.getId(),
                ActionStatus.CREATE,
                category.getName() + ": 메모가 추가됐어요");
        return MemoResponse.from(item);
    }

    @Transactional
    public MemoResponse updateMemo(
            Long roomId, Long memoId, Long userId, String content, long version) {
        RoomMember me = lockBoard(roomId, userId);
        MemoItem item = getMemoInRoom(roomId, memoId);
        // 방 잠금은 동시 요청을 직렬화할 뿐 낡은 화면의 덮어쓰기(lost update)는 막지 못해 version을 비교한다.
        checkVersion(item, version);

        if (!item.changeContent(content)) {
            return MemoResponse.from(item);
        }
        // 응답의 modifiedAt이 커밋 전에 갱신되도록 flush한다.
        memoItemRepository.flush();

        record(
                me,
                EntityType.MEMO,
                item.getId(),
                ActionStatus.UPDATE,
                item.getMemoCategory().getName() + ": 메모가 수정됐어요");
        return MemoResponse.from(item);
    }

    @Transactional
    public void deleteMemo(Long roomId, Long memoId, Long userId) {
        RoomMember me = lockBoard(roomId, userId);
        MemoItem item = getMemoInRoom(roomId, memoId);
        String categoryName = item.getMemoCategory().getName();

        memoItemRepository.delete(item);

        record(
                me,
                EntityType.MEMO,
                item.getId(),
                ActionStatus.DELETE,
                categoryName + ": 메모가 삭제됐어요");
    }

    // 방 잠금(lockBoard) 안에서 호출해야 동시 추가 시 순서값이 겹치지 않는다.
    private int nextCategorySortOrder(Long roomId) {
        return memoCategoryRepository
                .findTopByRoom_IdOrderBySortOrderDesc(roomId)
                .map(last -> last.getSortOrder() + SORT_GAP)
                .orElse(SORT_GAP);
    }

    // 방 잠금(lockBoard) 안에서 호출해야 동시 추가 시 순서값이 겹치지 않는다.
    private int nextMemoSortOrder(Long categoryId) {
        return memoItemRepository
                .findTopByMemoCategory_IdOrderBySortOrderDesc(categoryId)
                .map(last -> last.getSortOrder() + SORT_GAP)
                .orElse(SORT_GAP);
    }

    private RoomMember lockBoard(Long roomId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        requireMemoBoard(room);
        return me;
    }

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
