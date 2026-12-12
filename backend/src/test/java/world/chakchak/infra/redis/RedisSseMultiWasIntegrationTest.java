package world.chakchak.infra.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;
import world.chakchak.domain.changelog.dto.ChangeLogItemResponse;
import world.chakchak.domain.changelog.entity.ActionStatus;
import world.chakchak.domain.changelog.entity.EntityType;
import world.chakchak.domain.changelog.event.RoomEvent;
import world.chakchak.domain.changelog.service.ChangeLogStreamService;

@Testcontainers
class RedisSseMultiWasIntegrationTest {

    private static final String CHANNEL = "chakchak:sse:test-multi-was";

    @Container
    static GenericContainer<?> redis =
            new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    @Test
    @DisplayName("WAS 1에서 발행한 SSE 이벤트와 종료 신호가 Redis Pub/Sub을 거쳐 WAS 2로 전달된다")
    void deliversEventsAndCloseSignalsAcrossTwoWasInstances() throws Exception {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        LettuceConnectionFactory factory1 = createConnectionFactory();
        LettuceConnectionFactory factory2 = createConnectionFactory();

        ChangeLogStreamService was1Stream = mock(ChangeLogStreamService.class);
        ChangeLogStreamService was2Stream = mock(ChangeLogStreamService.class);

        CountDownLatch eventLatch = new CountDownLatch(2);
        CountDownLatch closeUserLatch = new CountDownLatch(2);
        AtomicReference<RoomEvent> was2ReceivedEvent = new AtomicReference<>();

        doAnswer(
                        invocation -> {
                            eventLatch.countDown();
                            return null;
                        })
                .when(was1Stream)
                .publish(any(RoomEvent.class));
        doAnswer(
                        invocation -> {
                            was2ReceivedEvent.set(invocation.getArgument(0));
                            eventLatch.countDown();
                            return null;
                        })
                .when(was2Stream)
                .publish(any(RoomEvent.class));
        doAnswer(
                        invocation -> {
                            closeUserLatch.countDown();
                            return null;
                        })
                .when(was1Stream)
                .closeConnectionsForUser(99L);
        doAnswer(
                        invocation -> {
                            closeUserLatch.countDown();
                            return null;
                        })
                .when(was2Stream)
                .closeConnectionsForUser(99L);

        RedisMessageListenerContainer container1 =
                startSubscriber(factory1, new RedisRoomEventSubscriber(was1Stream, jsonMapper));
        RedisMessageListenerContainer container2 =
                startSubscriber(factory2, new RedisRoomEventSubscriber(was2Stream, jsonMapper));

        try {
            StringRedisTemplate template1 = new StringRedisTemplate(factory1);
            template1.afterPropertiesSet();
            RedisRoomEventBroadcaster was1Broadcaster =
                    new RedisRoomEventBroadcaster(template1, jsonMapper, CHANNEL);

            // 구독 연결이 브로커에 등록될 짧은 시간 확보
            Thread.sleep(200);

            ChangeLogItemResponse item =
                    new ChangeLogItemResponse(
                            101L,
                            new ChangeLogItemResponse.ActorResponse(5L, "민수"),
                            EntityType.SCHEDULE_ITEM,
                            33L,
                            ActionStatus.UPDATE,
                            "민수님이 일정을 바꿨어요",
                            LocalDateTime.of(2026, 12, 12, 16, 0));

            was1Broadcaster.broadcast(new RoomEvent(77L, 101L, "activity", item));
            was1Broadcaster.closeUserConnections(99L);

            assertThat(eventLatch.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(closeUserLatch.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(was2ReceivedEvent.get()).isNotNull();
            assertThat(was2ReceivedEvent.get().roomId()).isEqualTo(77L);
            assertThat(was2ReceivedEvent.get().changeLogId()).isEqualTo(101L);
            assertThat(was2ReceivedEvent.get().data()).isEqualTo(item);
        } finally {
            container1.stop();
            container2.stop();
            container1.destroy();
            container2.destroy();
            factory1.destroy();
            factory2.destroy();
        }
    }

    private LettuceConnectionFactory createConnectionFactory() {
        RedisStandaloneConfiguration config =
                new RedisStandaloneConfiguration(redis.getHost(), redis.getFirstMappedPort());
        LettuceConnectionFactory factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        return factory;
    }

    private RedisMessageListenerContainer startSubscriber(
            LettuceConnectionFactory factory, RedisRoomEventSubscriber subscriber) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(subscriber, new ChannelTopic(CHANNEL));
        container.afterPropertiesSet();
        container.start();
        return container;
    }
}
