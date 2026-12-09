package world.chakchak.global.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 단일 서버 전제 인메모리 토큰 버킷. 다중 서버 확장 시 Redis 등 공유 저장소로 교체한다. */
@Component
public class RateLimiter {

    // 최장 제한 주기(1시간)보다 길게 두어 만료 시점에 이미 버킷이 가득 찬 상태만 정리한다.
    private static final Duration IDLE_EXPIRY = Duration.ofHours(2);
    private static final long MAX_KEYS = 100_000;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final Cache<String, Bucket> buckets =
            Caffeine.newBuilder().expireAfterAccess(IDLE_EXPIRY).maximumSize(MAX_KEYS).build();

    private final TimeMeter timeMeter;

    @Autowired
    public RateLimiter() {
        this(TimeMeter.SYSTEM_MILLISECONDS);
    }

    RateLimiter(TimeMeter timeMeter) {
        this.timeMeter = timeMeter;
    }

    /** 통과면 0, 거절이면 Retry-After에 쓸 남은 초(1 이상)를 돌려준다. */
    public long tryConsume(String key, RateLimit rule) {
        Bucket bucket = buckets.get(key, k -> newBucket(rule));
        long nanosToWait = bucket.tryConsumeAndReturnRemaining(1).getNanosToWaitForRefill();
        if (nanosToWait == 0) {
            return 0;
        }
        // Retry-After 헤더가 0초로 내려가지 않도록 초 단위로 올림한다.
        return (nanosToWait + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND;
    }

    public void clear() {
        buckets.invalidateAll();
    }

    private Bucket newBucket(RateLimit rule) {
        return Bucket.builder()
                .addLimit(limit ->
                        limit.capacity(rule.limit())
                                .refillGreedy(rule.limit(), Duration.ofSeconds(rule.perSeconds())))
                .withCustomTimePrecision(timeMeter)
                .build();
    }
}
