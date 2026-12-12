package world.chakchak.infra.redis;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 멀티 WAS SSE 모드(app.sse.broadcaster=redis)에서만 활성화되는 Redis Pub/Sub 구독 설정. */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "app.sse.broadcaster", havingValue = "redis")
public class RedisSseConfig {

    static final String SSE_SUBSCRIBER_EXECUTOR = "sseRedisSubscriberExecutor";

    /** 발행 순서를 지키기 위해 단일 스레드 실행기를 사용한다. */
    @Bean(name = SSE_SUBSCRIBER_EXECUTOR)
    public ThreadPoolTaskExecutor sseRedisSubscriberExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("sse-redis-sub-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(10_000);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setRejectedExecutionHandler((task, pool) ->
                log.error("SSE Redis 수신 대기열이 가득 차 이벤트를 버렸다: queue={}", pool.getQueue().size()));
        executor.initialize();
        return executor;
    }

    @Bean
    public RedisMessageListenerContainer sseRedisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisRoomEventSubscriber subscriber,
            @Qualifier(SSE_SUBSCRIBER_EXECUTOR) ThreadPoolTaskExecutor executor,
            @Value("${app.sse.redis-channel:chakchak:sse:events}") String channel) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setTaskExecutor(executor);
        container.addMessageListener(subscriber, new ChannelTopic(channel));
        return container;
    }
}
