package world.chakchak.domain.schedule.service;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.entity.EventKind;
import world.chakchak.domain.changelog.service.ChangeLogService;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.service.PlaceCandidateService;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.domain.room.service.RoomService;
import world.chakchak.domain.schedule.dto.AddItemRequest;
import world.chakchak.domain.schedule.dto.AddItemResponse;
import world.chakchak.domain.schedule.dto.DayChangeResponse;
import world.chakchak.domain.schedule.dto.DaySnapshot;
import world.chakchak.domain.schedule.dto.MoveItemRequest;
import world.chakchak.domain.schedule.dto.MoveItemResponse;
import world.chakchak.domain.schedule.dto.ScheduleBoardResponse;
import world.chakchak.domain.schedule.dto.ScheduleVersionConflictData;
import world.chakchak.domain.schedule.dto.ScheduleWarning;
import world.chakchak.domain.schedule.dto.SwapDayRequest;
import world.chakchak.domain.schedule.dto.SwapDayResponse;
import world.chakchak.domain.schedule.dto.UpdateItemRequest;
import world.chakchak.domain.schedule.entity.ScheduleDay;
import world.chakchak.domain.schedule.entity.ScheduleItem;
import world.chakchak.domain.schedule.errorcode.ScheduleErrorCode;
import world.chakchak.domain.schedule.repository.ScheduleDayRepository;
import world.chakchak.domain.schedule.repository.ScheduleItemRepository;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

@Service
@RequiredArgsConstructor
public class ScheduleBoardService {

    private static final int MAX_ITEMS_PER_DAY = 10;
    private static final int SORT_GAP = 1000;

    private final RoomService roomService;
    private final RoomMemberService roomMemberService;
    private final PlaceCandidateService placeCandidateService;
    private final ChangeLogService changeLogService;
    private final ScheduleDayRepository scheduleDayRepository;
    private final ScheduleItemRepository scheduleItemRepository;

    @Transactional(readOnly = true)
    public ScheduleBoardResponse getBoard(Long roomId, Long userId) {
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);

        Map<Long, List<ScheduleItem>> itemsByDay =
                scheduleItemRepository
                        .findAllByScheduleDay_Room_IdOrderBySortOrderAsc(roomId)
                        .stream()
                        .collect(Collectors.groupingBy(item -> item.getScheduleDay().getId()));

        List<DaySnapshot> days =
                scheduleDayRepository.findAllByRoom_IdOrderByDayIndexAsc(roomId).stream()
                        .map(day ->
                                DaySnapshot.of(
                                        day, itemsByDay.getOrDefault(day.getId(), List.of())))
                        .toList();
        return new ScheduleBoardResponse(me.getRoom().getStatus(), days);
    }

    @Transactional
    public AddItemResponse addItem(Long roomId, Long dayId, Long userId, AddItemRequest request) {
        RoomMember me = lockBoard(roomId, userId);
        Room room = me.getRoom();
        ScheduleDay day = getDayInRoom(roomId, dayId);
        checkVersion(day, request.dayVersion());
        PlaceCandidate place = placeCandidateService.getCandidateInRoom(roomId, request.placeId());

        List<ScheduleItem> items =
                new ArrayList<>(
                        scheduleItemRepository.findAllByScheduleDay_IdOrderBySortOrderAsc(dayId));
        requireWithinDayLimit(items);
        int position = positionAfter(items, request.afterItemId());
        int sortOrder = sortOrderAt(items, position);

        ScheduleItem item =
                scheduleItemRepository.save(
                        ScheduleItem.create(
                                day, place, sortOrder, request.startTime(), request.memo()));
        day.increaseVersion();
        items.add(position, item);

        changeLogService.record(
                room,
                me,
                EntityType.SCHEDULE_ITEM,
                item.getId(),
                EventKind.SCHEDULE_CHANGED,
                ActionStatus.CREATE,
                day.getDayIndex() + "일차 " + place.getName() + ": 추가됐어요");
        return new AddItemResponse(item.getId(), DaySnapshot.of(day, items));
    }

    @Transactional
    public MoveItemResponse moveItem(
            Long roomId, Long itemId, Long userId, MoveItemRequest request) {
        RoomMember me = lockBoard(roomId, userId);
        ScheduleItem item = getItemInRoom(roomId, itemId);
        ScheduleDay day = item.getScheduleDay();
        checkVersion(day, request.dayVersion());
        if (request.targetDayId() != null && !request.targetDayId().equals(day.getId())) {
            return moveToOtherDay(me, item, day, request);
        }

        List<ScheduleItem> others =
                new ArrayList<>(
                        scheduleItemRepository.findAllByScheduleDay_IdOrderBySortOrderAsc(
                                day.getId()));
        int oldPosition = others.indexOf(item);
        others.remove(item);
        int position = positionAfter(others, request.afterItemId());

        // 제자리 이동은 버전을 올리지 않아 같은 날을 보는 다른 멤버의 불필요한 버전 충돌을 막는다.
        if (position == oldPosition) {
            others.add(position, item);
            return new MoveItemResponse(DaySnapshot.of(day, others), null);
        }

        // 재정렬 시 기존 sort_order와 DB UNIQUE 충돌을 피하기 위해 미사용 값 0으로 임시 이동한다.
        item.changeSortOrder(0);
        item.changeSortOrder(sortOrderAt(others, position));
        day.increaseVersion();
        others.add(position, item);

        changeLogService.record(
                me.getRoom(),
                me,
                EntityType.SCHEDULE_ITEM,
                item.getId(),
                EventKind.SCHEDULE_CHANGED,
                ActionStatus.UPDATE,
                day.getDayIndex() + "일차 " + item.getPlaceCandidate().getName() + ": 순서가 바뀌었어요");
        return new MoveItemResponse(DaySnapshot.of(day, others), null);
    }

    private MoveItemResponse moveToOtherDay(
            RoomMember me, ScheduleItem item, ScheduleDay from, MoveItemRequest request) {
        Room room = me.getRoom();
        ScheduleDay to = getDayInRoom(room.getId(), request.targetDayId());
        checkVersion(to, request.targetDayVersion());

        List<ScheduleItem> toItems =
                new ArrayList<>(
                        scheduleItemRepository.findAllByScheduleDay_IdOrderBySortOrderAsc(
                                to.getId()));
        requireWithinDayLimit(toItems);
        int position = positionAfter(toItems, request.afterItemId());
        int sortOrder = sortOrderAt(toItems, position);

        List<ScheduleItem> fromItems =
                new ArrayList<>(
                        scheduleItemRepository.findAllByScheduleDay_IdOrderBySortOrderAsc(
                                from.getId()));
        fromItems.remove(item);

        item.moveTo(to, sortOrder);
        from.increaseVersion();
        to.increaseVersion();
        toItems.add(position, item);

        changeLogService.record(
                room,
                me,
                EntityType.SCHEDULE_ITEM,
                item.getId(),
                EventKind.SCHEDULE_CHANGED,
                ActionStatus.UPDATE,
                from.getDayIndex()
                        + "일차 "
                        + item.getPlaceCandidate().getName()
                        + ": "
                        + to.getDayIndex()
                        + "일차로 옮겼어요");
        return new MoveItemResponse(DaySnapshot.of(to, toItems), DaySnapshot.of(from, fromItems));
    }

    @Transactional
    public DayChangeResponse updateItem(
            Long roomId, Long itemId, Long userId, UpdateItemRequest request) {
        RoomMember me = lockBoard(roomId, userId);
        ScheduleItem item = getItemInRoom(roomId, itemId);
        ScheduleDay day = item.getScheduleDay();
        checkVersion(day, request.dayVersion());

        LocalTime oldTime = item.getStartTime();
        boolean timeChanged = !Objects.equals(oldTime, request.startTime());
        boolean memoChanged = !Objects.equals(item.getMemo(), request.memo());
        if (timeChanged || memoChanged) {
            item.update(request.startTime(), request.memo());
            day.increaseVersion();
            changeLogService.record(
                    me.getRoom(),
                    me,
                    EntityType.SCHEDULE_ITEM,
                    item.getId(),
                    EventKind.SCHEDULE_CHANGED,
                    ActionStatus.UPDATE,
                    changeSummary(day, item, oldTime, timeChanged, memoChanged));
        }

        List<ScheduleItem> items =
                scheduleItemRepository.findAllByScheduleDay_IdOrderBySortOrderAsc(day.getId());
        return new DayChangeResponse(DaySnapshot.of(day, items), timeOrderWarnings(items, item));
    }

    @Transactional
    public DayChangeResponse deleteItem(Long roomId, Long itemId, Long userId, long dayVersion) {
        RoomMember me = lockBoard(roomId, userId);
        ScheduleItem item = getItemInRoom(roomId, itemId);
        ScheduleDay day = item.getScheduleDay();
        checkVersion(day, dayVersion);

        List<ScheduleItem> remainingItems =
                new ArrayList<>(
                        scheduleItemRepository.findAllByScheduleDay_IdOrderBySortOrderAsc(
                                day.getId()));
        remainingItems.remove(item);

        scheduleItemRepository.delete(item);
        day.increaseVersion();

        changeLogService.record(
                me.getRoom(),
                me,
                EntityType.SCHEDULE_ITEM,
                item.getId(),
                EventKind.SCHEDULE_CHANGED,
                ActionStatus.DELETE,
                day.getDayIndex() + "일차 " + item.getPlaceCandidate().getName() + ": 삭제됐어요");
        return new DayChangeResponse(DaySnapshot.of(day, remainingItems), List.of());
    }

    @Transactional
    public SwapDayResponse swapDays(Long roomId, Long dayId, Long userId, SwapDayRequest request) {
        RoomMember me = lockBoard(roomId, userId);
        if (dayId.equals(request.otherDayId())) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        ScheduleDay day = getDayInRoom(roomId, dayId);
        ScheduleDay other = getDayInRoom(roomId, request.otherDayId());
        checkVersion(day, request.dayVersion());
        checkVersion(other, request.otherDayVersion());

        int dayIndex = day.getDayIndex();
        int otherIndex = other.getDayIndex();
        swapDayIndexes(day, other);
        day.increaseVersion();
        other.increaseVersion();

        Room room = me.getRoom();
        changeLogService.record(
                room,
                me,
                EntityType.PLAN_ROOM,
                room.getId(),
                EventKind.SCHEDULE_CHANGED,
                ActionStatus.UPDATE,
                Math.min(dayIndex, otherIndex)
                        + "일차와 "
                        + Math.max(dayIndex, otherIndex)
                        + "일차 일정을 서로 바꿨어요");
        List<DaySnapshot> days =
                Stream.of(day, other)
                        .sorted(Comparator.comparingInt(ScheduleDay::getDayIndex))
                        .map(d ->
                                DaySnapshot.of(
                                        d,
                                        scheduleItemRepository
                                                .findAllByScheduleDay_IdOrderBySortOrderAsc(
                                                        d.getId())))
                        .toList();
        return new SwapDayResponse(days);
    }

    private void swapDayIndexes(ScheduleDay day, ScheduleDay other) {
        int dayIndex = day.getDayIndex();
        int otherIndex = other.getDayIndex();
        // (plan_room_id, day_index) UNIQUE 제약을 피하기 위해 미사용 값 0으로 임시 이동 후 flush한다.
        day.changeDayIndex(0);
        scheduleDayRepository.flush();
        other.changeDayIndex(dayIndex);
        scheduleDayRepository.flush();
        day.changeDayIndex(otherIndex);
    }

    private void requireWithinDayLimit(List<ScheduleItem> items) {
        if (items.size() >= MAX_ITEMS_PER_DAY) {
            throw new BusinessException(ScheduleErrorCode.DAY_ITEM_LIMIT_EXCEEDED);
        }
    }

    private RoomMember lockBoard(Long roomId, Long userId) {
        Room room = roomService.getForUpdate(roomId);
        RoomMember me = roomMemberService.getActiveMember(roomId, userId);
        if (room.getStatus() != RoomStatus.PLANNING) {
            throw new BusinessException(ScheduleErrorCode.BOARD_LOCKED);
        }
        return me;
    }

    private ScheduleDay getDayInRoom(Long roomId, Long dayId) {
        return scheduleDayRepository
                .findByIdAndRoom_Id(dayId, roomId)
                .orElseThrow(() -> new BusinessException(ScheduleErrorCode.SCHEDULE_DAY_NOT_FOUND));
    }

    private ScheduleItem getItemInRoom(Long roomId, Long itemId) {
        return scheduleItemRepository
                .findByIdAndScheduleDay_Room_Id(itemId, roomId)
                .orElseThrow(
                        () -> new BusinessException(ScheduleErrorCode.SCHEDULE_ITEM_NOT_FOUND));
    }

    private void checkVersion(ScheduleDay day, long dayVersion) {
        if (!day.isSameVersion(dayVersion)) {
            throw new BusinessException(
                    ScheduleErrorCode.SCHEDULE_VERSION_CONFLICT,
                    new ScheduleVersionConflictData(day.getId(), day.getVersion()));
        }
    }

    private int positionAfter(List<ScheduleItem> items, Long afterItemId) {
        if (afterItemId == null) {
            return 0;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getId().equals(afterItemId)) {
                return i + 1;
            }
        }
        throw new BusinessException(ScheduleErrorCode.SCHEDULE_ITEM_NOT_FOUND);
    }

    private int sortOrderAt(List<ScheduleItem> items, int position) {
        if (position == items.size()) {
            return items.isEmpty() ? SORT_GAP : items.get(position - 1).getSortOrder() + SORT_GAP;
        }
        int before = position == 0 ? 0 : items.get(position - 1).getSortOrder();
        int after = items.get(position).getSortOrder();
        if (after - before < 2) {
            renumber(items);
            return sortOrderAt(items, position);
        }
        return (before + after) / 2;
    }

    private void renumber(List<ScheduleItem> items) {
        // (schedule_day_id, sort_order) UNIQUE 충돌을 피하기 위해 음수로 먼저 flush한 뒤 양수 간격을 다시 부여한다.
        for (int i = 0; i < items.size(); i++) {
            items.get(i).changeSortOrder(-(i + 1));
        }
        scheduleItemRepository.flush();
        for (int i = 0; i < items.size(); i++) {
            items.get(i).changeSortOrder((i + 1) * SORT_GAP);
        }
        scheduleItemRepository.flush();
    }

    private String changeSummary(
            ScheduleDay day,
            ScheduleItem item,
            LocalTime oldTime,
            boolean timeChanged,
            boolean memoChanged) {
        List<String> changes = new ArrayList<>();
        if (timeChanged) {
            changes.add(timeText(oldTime) + " → " + timeText(item.getStartTime()));
        }
        if (memoChanged) {
            changes.add("메모가 바뀌었어요");
        }
        return day.getDayIndex()
                + "일차 "
                + item.getPlaceCandidate().getName()
                + ": "
                + String.join(", ", changes);
    }

    private String timeText(LocalTime time) {
        return time == null ? "시간 미정" : time.toString();
    }

    private List<ScheduleWarning> timeOrderWarnings(List<ScheduleItem> items, ScheduleItem item) {
        LocalTime time = item.getStartTime();
        if (time == null) {
            return List.of();
        }
        int index = items.indexOf(item);
        LocalTime before = index > 0 ? items.get(index - 1).getStartTime() : null;
        LocalTime after = index < items.size() - 1 ? items.get(index + 1).getStartTime() : null;
        boolean mismatch =
                (before != null && time.isBefore(before)) || (after != null && time.isAfter(after));
        return mismatch ? List.of(ScheduleWarning.TIME_ORDER_MISMATCH) : List.of();
    }
}
