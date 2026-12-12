package world.chakchak.infra.google;

import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import world.chakchak.domain.place.errorcode.PlaceErrorCode;
import world.chakchak.global.error.BusinessException;

/**
 * Google Places API 호출에 대한 서버 전역 분당·일일 상한 가드.
 *
 * <p>사용자별 호출 제한을 여러 계정으로 우회하더라도 과금이 무료 티어 한도를 넘지 않도록 차단한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GooglePlacesQuotaGuard {

    private static final long MILLIS_PER_MINUTE = 60_000L;

    private final GooglePlacesProperties properties;
    private final Clock clock;

    private long currentMinuteEpoch = Long.MIN_VALUE;
    private int currentMinuteCount = 0;
    private LocalDate currentDate;
    private int currentDayCount = 0;

    public synchronized void acquire() {
        long minuteEpoch = clock.millis() / MILLIS_PER_MINUTE;
        LocalDate today = LocalDate.now(clock);

        if (minuteEpoch != currentMinuteEpoch) {
            currentMinuteEpoch = minuteEpoch;
            currentMinuteCount = 0;
        }
        if (!today.equals(currentDate)) {
            currentDate = today;
            currentDayCount = 0;
        }

        if (currentMinuteCount >= properties.globalMinuteLimit()) {
            log.warn(
                    "Google Places 전역 분당 호출 상한 도달: count={} limit={}",
                    currentMinuteCount,
                    properties.globalMinuteLimit());
            throw new BusinessException(PlaceErrorCode.PLACES_QUOTA_EXCEEDED);
        }
        if (currentDayCount >= properties.globalDailyLimit()) {
            log.warn(
                    "Google Places 전역 일일 호출 상한 도달: date={} count={} limit={}",
                    today,
                    currentDayCount,
                    properties.globalDailyLimit());
            throw new BusinessException(PlaceErrorCode.PLACES_QUOTA_EXCEEDED);
        }

        currentMinuteCount++;
        currentDayCount++;
    }
}
