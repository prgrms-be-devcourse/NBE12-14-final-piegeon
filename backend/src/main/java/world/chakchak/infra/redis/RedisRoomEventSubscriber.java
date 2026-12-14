package world.chakchak.infra.redis;

import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import world.chakchak.domain.changelog.dto.ChangeLogItemResponse;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.changelog.service.ChangeLogStreamService;

/** Redis Pub/Sub 채널에서 수신한 SSE 이벤트·종료 신호를 현재 WAS의 로컬 SSE 연결에 반영한다. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.sse.broadcaster", havingValue = "redis")
public class RedisRoomEventSubscriber implements MessageListener {

    private final ChangeLogStreamService changeLogStreamService;
    private final JsonMapper jsonMapper;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String raw = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            RedisSseMessage envelope = jsonMapper.readValue(raw, RedisSseMessage.class);
            if (envelope == null || envelope.type() == null) {
                log.warn("SSE Redis 메시지에 type이 없어 무시한다");
                return;
            }
            dispatch(envelope);
        } catch (RuntimeException e) {
            log.error("SSE Redis 메시지 처리 실패", e);
        }
    }

    private void dispatch(RedisSseMessage envelope) {
        switch (envelope.type()) {
            case ROOM_EVENT -> {
                Object data = deserializePayload(envelope.eventName(), envelope.payloadJson());
                RoomEvent event =
                        new RoomEvent(
                                envelope.roomId(),
                                envelope.changeLogId(),
                                envelope.eventName(),
                                data);
                changeLogStreamService.publish(event);
            }
            case CLOSE_MEMBER ->
                    changeLogStreamService.closeConnectionsForMember(
                            envelope.roomId(), envelope.memberId());
            case CLOSE_USER -> changeLogStreamService.closeConnectionsForUser(envelope.userId());
        }
    }

    private Object deserializePayload(String eventName, String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return "";
        }
        if ("activity".equals(eventName)) {
            return jsonMapper.readValue(payloadJson, ChangeLogItemResponse.class);
        }
        return jsonMapper.readValue(payloadJson, Object.class);
    }
}
