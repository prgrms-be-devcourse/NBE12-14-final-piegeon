package world.chakchak.domain.changelog.service;

import world.chakchak.domain.changelog.event.RoomEvent;

/**
 * 실시간 SSE 이벤트와 연결 종료 신호를 전파하는 포트.
 *
 * <p>단일 WAS에서는 인메모리 구현체가 로컬 연결에 바로 전달하고, 멀티 WAS에서는 Redis Pub/Sub 구현체가 모든 인스턴스에 전파한다.
 */
public interface RoomEventBroadcaster {

    void broadcast(RoomEvent event);

    void closeMemberConnections(Long roomId, Long memberId);

    void closeUserConnections(Long userId);
}
