package world.chakchak.infra.redis;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.changelog.service.RoomEventBroadcaster;

/** 멀티 WAS 환경용 SSE 전파 구현체. Redis Pub/Sub 채널로 발행해 모든 WAS 인스턴스의 구독자가 수신하게 한다. */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.sse.broadcaster", havingValue = "redis")
public class RedisRoomEventBroadcaster implements RoomEventBroadcaster {

    private final StringRedisTemplate stringRedisTemplate;
    private final JsonMapper jsonMapper;
    private final String channel;

    public RedisRoomEventBroadcaster(
            StringRedisTemplate stringRedisTemplate,
            JsonMapper jsonMapper,
            @Value("${app.sse.redis-channel:chakchak:sse:events}") String channel) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.jsonMapper = jsonMapper;
        this.channel = channel;
    }

    @Override
    public void broadcast(RoomEvent event) {
        try {
            String payloadJson = jsonMapper.writeValueAsString(event.data());
            RedisSseMessage envelope =
                    RedisSseMessage.roomEvent(
                            event.roomId(), event.changeLogId(), event.name(), payloadJson);
            publish(envelope);
        } catch (RuntimeException e) {
            log.error(
                    "SSE Redis 이벤트 발행 실패: roomId={} name={} changeLogId={}",
                    event.roomId(),
                    event.name(),
                    event.changeLogId(),
                    e);
        }
    }

    @Override
    public void closeMemberConnections(Long roomId, Long memberId) {
        publish(RedisSseMessage.closeMember(roomId, memberId));
    }

    @Override
    public void closeUserConnections(Long userId) {
        publish(RedisSseMessage.closeUser(userId));
    }

    private void publish(RedisSseMessage envelope) {
        try {
            String serialized = jsonMapper.writeValueAsString(envelope);
            stringRedisTemplate.convertAndSend(channel, serialized);
        } catch (RuntimeException e) {
            log.error("SSE Redis 메시지 발행 실패: type={}", envelope.type(), e);
        }
    }
}
