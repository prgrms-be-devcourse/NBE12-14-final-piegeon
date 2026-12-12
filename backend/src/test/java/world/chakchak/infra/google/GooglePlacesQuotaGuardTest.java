package world.chakchak.infra.google;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import world.chakchak.domain.place.errorcode.PlaceErrorCode;
import world.chakchak.global.error.BusinessException;

class GooglePlacesQuotaGuardTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @Nested
    class Acquire {

        @Nested
        class Success {

            @Test
            @DisplayName("분당 상한에 도달해도 다음 분이 되면 다시 호출할 수 있다")
            void resetsMinuteWindowWhenMinuteAdvances() {
                MutableClock clock = new MutableClock(Instant.parse("2026-12-12T00:00:00Z"), SEOUL);
                GooglePlacesProperties properties =
                        new GooglePlacesProperties(
                                "test-key", "https://example.com", Duration.ofSeconds(3), 2, 10);
                GooglePlacesQuotaGuard guard = new GooglePlacesQuotaGuard(properties, clock);

                guard.acquire();
                guard.acquire();
                assertThatThrownBy(guard::acquire)
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(PlaceErrorCode.PLACES_QUOTA_EXCEEDED);

                clock.advance(Duration.ofMinutes(1));
                assertThatCode(guard::acquire).doesNotThrowAnyException();
            }

            @Test
            @DisplayName("일일 상한에 도달해도 한국 시각 자정이 지나면 다시 호출할 수 있다")
            void resetsDailyWindowAtSeoulMidnight() {
                MutableClock clock = new MutableClock(Instant.parse("2026-12-12T14:59:30Z"), SEOUL);
                GooglePlacesProperties properties =
                        new GooglePlacesProperties(
                                "test-key", "https://example.com", Duration.ofSeconds(3), 10, 2);
                GooglePlacesQuotaGuard guard = new GooglePlacesQuotaGuard(properties, clock);

                guard.acquire();
                guard.acquire();
                assertThatThrownBy(guard::acquire)
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(PlaceErrorCode.PLACES_QUOTA_EXCEEDED);

                clock.advance(Duration.ofSeconds(31));
                assertThatCode(guard::acquire).doesNotThrowAnyException();
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("전역 일일 호출 상한을 넘으면 PLACES_QUOTA_EXCEEDED를 던진다")
            void blocksWhenDailyLimitExceeded() {
                MutableClock clock = new MutableClock(Instant.parse("2026-12-12T00:00:00Z"), SEOUL);
                GooglePlacesProperties properties =
                        new GooglePlacesProperties(
                                "test-key", "https://example.com", Duration.ofSeconds(3), 10, 3);
                GooglePlacesQuotaGuard guard = new GooglePlacesQuotaGuard(properties, clock);

                guard.acquire();
                clock.advance(Duration.ofMinutes(1));
                guard.acquire();
                clock.advance(Duration.ofMinutes(1));
                guard.acquire();

                assertThatThrownBy(guard::acquire)
                        .isInstanceOf(BusinessException.class)
                        .extracting("errorCode")
                        .isEqualTo(PlaceErrorCode.PLACES_QUOTA_EXCEEDED);
            }
        }
    }

    private static final class MutableClock extends Clock {

        private Instant current;
        private final ZoneId zone;

        private MutableClock(Instant initial, ZoneId zone) {
            this.current = initial;
            this.zone = zone;
        }

        private void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current, zone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
