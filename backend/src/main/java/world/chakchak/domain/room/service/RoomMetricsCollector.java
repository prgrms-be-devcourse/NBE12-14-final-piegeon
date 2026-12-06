package world.chakchak.domain.room.service;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.room.repository.RoomRepository.RoomTypeStatusCountProjection;

/**
 * 여행방 종류·상태별 개수를 Prometheus 지표({@code chakchak_rooms_count})로 노출한다.
 *
 * <p>스크래프 요청마다 DB를 치지 않고 스케줄러가 1분마다 한 번 집계해 메모리에 둔 값을 읽는다. 모든 {@code (RoomType, RoomStatus)} 조합을
 * 0으로 미리 등록해 두어 시계열 개수를 10개로 고정하고, 해당 방이 없을 때도 {@code No data} 대신 {@code 0}이 보이게 한다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RoomMetricsCollector implements MeterBinder {

    public static final String METRIC_ROOMS_COUNT = "chakchak.rooms.count";

    private final RoomRepository roomRepository;
    private final Map<RoomType, Map<RoomStatus, AtomicLong>> counters = initCounters();

    private static Map<RoomType, Map<RoomStatus, AtomicLong>> initCounters() {
        Map<RoomType, Map<RoomStatus, AtomicLong>> map = new EnumMap<>(RoomType.class);
        for (RoomType type : RoomType.values()) {
            Map<RoomStatus, AtomicLong> byStatus = new EnumMap<>(RoomStatus.class);
            for (RoomStatus status : RoomStatus.values()) {
                byStatus.put(status, new AtomicLong(0));
            }
            map.put(type, byStatus);
        }
        return map;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (RoomType type : RoomType.values()) {
            for (RoomStatus status : RoomStatus.values()) {
                AtomicLong counter = counters.get(type).get(status);
                Gauge.builder(METRIC_ROOMS_COUNT, counter, AtomicLong::get)
                        .description("여행방 종류·상태별 개수")
                        .tag("room_type", type.name())
                        .tag("status", status.name())
                        .register(registry);
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void refreshOnReady() {
        refresh();
    }

    @Scheduled(cron = "${app.scheduler.room-metrics-cron}", zone = "Asia/Seoul")
    public void refresh() {
        List<RoomTypeStatusCountProjection> rows;
        try {
            rows = roomRepository.countByRoomTypeAndStatus();
        } catch (RuntimeException e) {
            log.warn("여행방 모니터링 지표 갱신 실패", e);
            return;
        }

        Map<RoomType, Map<RoomStatus, Long>> snapshot = new EnumMap<>(RoomType.class);
        for (RoomTypeStatusCountProjection row : rows) {
            if (row.getRoomType() == null || row.getStatus() == null) {
                continue;
            }
            snapshot.computeIfAbsent(row.getRoomType(), ignored -> new EnumMap<>(RoomStatus.class))
                    .put(row.getStatus(), row.getCount());
        }

        for (RoomType type : RoomType.values()) {
            Map<RoomStatus, Long> typeSnapshot = snapshot.get(type);
            Map<RoomStatus, AtomicLong> typeCounters = counters.get(type);
            for (RoomStatus status : RoomStatus.values()) {
                long value = typeSnapshot == null ? 0L : typeSnapshot.getOrDefault(status, 0L);
                typeCounters.get(status).set(value);
            }
        }
    }
}
