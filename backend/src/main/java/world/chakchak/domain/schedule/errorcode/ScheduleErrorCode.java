package world.chakchak.domain.schedule.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum ScheduleErrorCode implements ErrorCode {
    SCHEDULE_DAY_NOT_FOUND(HttpStatus.NOT_FOUND, "일정에서 그 날짜를 찾을 수 없어요."),
    SCHEDULE_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "일정 블록을 찾을 수 없어요."),
    BOARD_LOCKED(HttpStatus.CONFLICT, "지금 단계에서는 일정을 고칠 수 없어요."),
    SCHEDULE_VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 멤버가 먼저 일정을 고쳤어요. 최신 일정을 다시 불러와 주세요."),
    DAY_ITEM_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "일정은 하루에 10칸까지 넣을 수 있어요.");

    private final HttpStatus status;
    private final String message;
}
