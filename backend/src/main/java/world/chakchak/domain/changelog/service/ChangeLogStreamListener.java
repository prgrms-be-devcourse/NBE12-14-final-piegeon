package world.chakchak.domain.changelog.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.changelog.event.RoomMemberLeftEvent;

@Component
@RequiredArgsConstructor
public class ChangeLogStreamListener {

    private final RoomEventBroadcaster roomEventBroadcaster;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publishAfterCommit(RoomEvent event) {
        roomEventBroadcaster.broadcast(event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void closeConnectionsAfterMemberLeft(RoomMemberLeftEvent event) {
        roomEventBroadcaster.closeMemberConnections(event.roomId(), event.memberId());
    }
}
