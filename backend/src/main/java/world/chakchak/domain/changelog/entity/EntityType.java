package world.chakchak.domain.changelog.entity;

public enum EntityType {
    MEMBER,
    PLAN_ROOM,
    AGENDA,
    PLACE_CANDIDATE,
    SCHEDULE_ITEM,
    // 메모 보드 (조율 방이 아닌 방). entity_id가 가리키는 행이 달라서 메모 카테고리와 메모를 나눈다
    MEMO_CATEGORY,
    MEMO
}
