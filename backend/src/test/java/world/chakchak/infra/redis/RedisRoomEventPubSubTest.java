package world.chakchak.infra.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;
import world.chakchak.domain.changelog.dto.ChangeLogItemResponse;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.changelog.service.ChangeLogStreamService;

class RedisRoomEventPubSubTest {

    private static final String CHANNEL = "chakchak:sse:events";

    private JsonMapper jsonMapper;
    private StringRedisTemplate redisTemplate;
    private ChangeLogStreamService streamService;
    private RedisRoomEventBroadcaster broadcaster;
    private RedisRoomEventSubscriber subscriber;

    @BeforeEach
    void setUp() {
        jsonMapper = JsonMapper.builder().build();
        redisTemplate = mock(StringRedisTemplate.class);
        streamService = mock(ChangeLogStreamService.class);
        broadcaster = new RedisRoomEventBroadcaster(redisTemplate, jsonMapper, CHANNEL);
        subscriber = new RedisRoomEventSubscriber(streamService, jsonMapper);
    }

    @Nested
    class BroadcastAndReceive {

        @Nested
        class Success {

            @Test
            @DisplayName("activity 이벤트를 Redis로 발행하고 수신하면 ChangeLogItemResponse로 복원해 로컬에 전달한다")
            void roundTripsActivityEvent() {
                ChangeLogItemResponse item =
                        new ChangeLogItemResponse(
                                42L,
                                new ChangeLogItemResponse.ActorResponse(3L, "테스터"),
                                EntityType.MEMBER,
                                7L,
                                ActionStatus.CREATE,
                                "테스터님이 들어왔어요",
                                LocalDateTime.of(2026, 12, 12, 15, 0));
                RoomEvent original = new RoomEvent(10L, 42L, "activity", item);

                broadcaster.broadcast(original);

                ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
                verify(redisTemplate).convertAndSend(eq(CHANNEL), messageCaptor.capture());

                deliverToSubscriber(messageCaptor.getValue());

                ArgumentCaptor<RoomEvent> deliveredCaptor =
                        ArgumentCaptor.forClass(RoomEvent.class);
                verify(streamService).publish(deliveredCaptor.capture());
                RoomEvent delivered = deliveredCaptor.getValue();
                assertThat(delivered.roomId()).isEqualTo(10L);
                assertThat(delivered.changeLogId()).isEqualTo(42L);
                assertThat(delivered.name()).isEqualTo("activity");
                assertThat(delivered.data()).isEqualTo(item);
            }

            @Test
            @DisplayName("일시 이벤트도 Redis로 발행하고 수신하면 동일한 이벤트 이름과 데이터로 전달한다")
            void roundTripsTransientEvent() {
                RoomEvent original =
                        new RoomEvent(10L, null, "survey.submitted", Map.of("submittedCount", 2));

                broadcaster.broadcast(original);

                ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
                verify(redisTemplate).convertAndSend(eq(CHANNEL), messageCaptor.capture());

                deliverToSubscriber(messageCaptor.getValue());

                ArgumentCaptor<RoomEvent> deliveredCaptor =
                        ArgumentCaptor.forClass(RoomEvent.class);
                verify(streamService).publish(deliveredCaptor.capture());
                RoomEvent delivered = deliveredCaptor.getValue();
                assertThat(delivered.roomId()).isEqualTo(10L);
                assertThat(delivered.changeLogId()).isNull();
                assertThat(delivered.name()).isEqualTo("survey.submitted");
                assertThat(delivered.data()).isEqualTo(Map.of("submittedCount", 2));
            }

            @Test
            @DisplayName("멤버 퇴장과 로그아웃 종료 신호를 Redis로 전파해 다른 WAS의 SSE 연결도 닫는다")
            void propagatesCloseSignals() {
                broadcaster.closeMemberConnections(10L, 5L);
                broadcaster.closeUserConnections(99L);

                ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
                verify(redisTemplate, org.mockito.Mockito.times(2))
                        .convertAndSend(eq(CHANNEL), messageCaptor.capture());

                deliverToSubscriber(messageCaptor.getAllValues().get(0));
                deliverToSubscriber(messageCaptor.getAllValues().get(1));

                verify(streamService).closeConnectionsForMember(10L, 5L);
                verify(streamService).closeConnectionsForUser(99L);
            }
        }
    }

    private void deliverToSubscriber(String payload) {
        DefaultMessage message =
                new DefaultMessage(
                        CHANNEL.getBytes(StandardCharsets.UTF_8),
                        payload.getBytes(StandardCharsets.UTF_8));
        subscriber.onMessage(message, null);
    }
}
