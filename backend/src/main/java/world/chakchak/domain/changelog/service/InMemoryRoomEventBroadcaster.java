package world.chakchak.domain.changelog.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import world.chakchak.domain.changelog.event.RoomEvent;

/** 단일 WAS 환경의 기본 구현체. 외부 브로커 없이 현재 인스턴스의 SSE 연결에 즉시 전달한다. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "app.sse.broadcaster",
        havingValue = "in-memory",
        matchIfMissing = true)
public class InMemoryRoomEventBroadcaster implements RoomEventBroadcaster {

    private final ChangeLogStreamService changeLogStreamService;

    @Override
    public void broadcast(RoomEvent event) {
        changeLogStreamService.publish(event);
    }

    @Override
    public void closeMemberConnections(Long roomId, Long memberId) {
        changeLogStreamService.closeConnectionsForMember(roomId, memberId);
    }

    @Override
    public void closeUserConnections(Long userId) {
        changeLogStreamService.closeConnectionsForUser(userId);
    }
}
