package world.chakchak.domain.changelog.entity;

public enum EventKind {
    MEMBER_JOINED,
    MEMBER_LEFT,
    SURVEY_CLOSED,
    COORDINATION_COMPLETED,
    AGENDA_OPENED,
    AGENDA_RESOLVED,
    AGENDA_EXPIRED,
    PLACE_REGISTERED,
    PLACE_DELETED,
    PLACE_STAGE_CHANGED,
    PLACE_CONFIRMED,
    SCHEDULE_CHANGED,
    PLAN_FINALIZED,
    // 메모 카테고리나 메모를 추가, 수정, 삭제했다
    MEMO_BOARD_CHANGED
}
