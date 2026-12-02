package world.chakchak.domain.room.dto;

public enum NotJoinableReason {
    LOGIN_REQUIRED,
    ALREADY_MEMBER,
    REJOIN_NOT_ALLOWED,
    ROOM_EXPIRED,
    ROOM_CAPACITY_EXCEEDED
}
