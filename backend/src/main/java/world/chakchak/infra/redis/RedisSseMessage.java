package world.chakchak.infra.redis;

/**
 * Redis Pub/Sub 채널로 WAS 인스턴스 간에 주고받는 SSE 제어·이벤트 봉투.
 *
 * <p>activity 이벤트는 재연결 커서와 버퍼 정렬에 쓰이므로 역직렬화 시 {@code ChangeLogItemResponse}로 복원하고, 나머지 일시 이벤트는 범용
 * JSON 객체로 복원해 그대로 SSE로 내보낸다.
 */
public record RedisSseMessage(
        Type type,
        Long roomId,
        Long memberId,
        Long userId,
        Long changeLogId,
        String eventName,
        String payloadJson) {

    public enum Type {
        ROOM_EVENT,
        CLOSE_MEMBER,
        CLOSE_USER
    }

    public static RedisSseMessage roomEvent(
            Long roomId, Long changeLogId, String eventName, String payloadJson) {
        return new RedisSseMessage(
                Type.ROOM_EVENT, roomId, null, null, changeLogId, eventName, payloadJson);
    }

    public static RedisSseMessage closeMember(Long roomId, Long memberId) {
        return new RedisSseMessage(Type.CLOSE_MEMBER, roomId, memberId, null, null, null, null);
    }

    public static RedisSseMessage closeUser(Long userId) {
        return new RedisSseMessage(Type.CLOSE_USER, null, null, userId, null, null, null);
    }
}
