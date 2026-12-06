package world.chakchak.domain.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.room.repository.RoomRepository.RoomTypeStatusCountProjection;
import world.chakchak.domain.room.service.RoomMetricsCollector;

class RoomMetricsCollectorTest {

    private RoomRepository roomRepository;
    private SimpleMeterRegistry registry;
    private RoomMetricsCollector collector;

    @BeforeEach
    void setUp() {
        roomRepository = mock(RoomRepository.class);
        registry = new SimpleMeterRegistry();
        collector = new RoomMetricsCollector(roomRepository);
        collector.bindTo(registry);
    }

    private RoomTypeStatusCountProjection row(RoomType type, RoomStatus status, long count) {
        return new RoomTypeStatusCountProjection() {
            @Override
            public RoomType getRoomType() {
                return type;
            }

            @Override
            public RoomStatus getStatus() {
                return status;
            }

            @Override
            public long getCount() {
                return count;
            }
        };
    }

    private double gaugeValue(RoomType type, RoomStatus status) {
        Gauge gauge =
                registry.find(RoomMetricsCollector.METRIC_ROOMS_COUNT)
                        .tag("room_type", type.name())
                        .tag("status", status.name())
                        .gauge();
        assertThat(gauge).isNotNull();
        return gauge.value();
    }

    @Test
    @DisplayName("초기 등록 시 모든 방 종류·상태 조합 게이지가 0으로 노출된다")
    void registersAllRoomTypeAndStatusCombinationsAtZero() {
        int expectedCount = RoomType.values().length * RoomStatus.values().length;
        assertThat(registry.find(RoomMetricsCollector.METRIC_ROOMS_COUNT).gauges())
                .hasSize(expectedCount);

        for (RoomType type : RoomType.values()) {
            for (RoomStatus status : RoomStatus.values()) {
                assertThat(gaugeValue(type, status)).isZero();
            }
        }
    }

    @Test
    @DisplayName("refresh 호출 시 방 종류·상태별 개수가 반영되고, 이후 사라진 조합은 0으로 돌아간다")
    void updatesAndResetsGaugesOnRefresh() {
        when(roomRepository.countByRoomTypeAndStatus())
                .thenReturn(
                        List.of(
                                row(RoomType.COORDINATED, RoomStatus.SURVEYING, 4),
                                row(RoomType.COORDINATED, RoomStatus.PLANNING, 2),
                                row(RoomType.FREE, RoomStatus.PLANNING, 5)));

        collector.refresh();

        assertThat(gaugeValue(RoomType.COORDINATED, RoomStatus.SURVEYING)).isEqualTo(4.0);
        assertThat(gaugeValue(RoomType.COORDINATED, RoomStatus.PLANNING)).isEqualTo(2.0);
        assertThat(gaugeValue(RoomType.FREE, RoomStatus.PLANNING)).isEqualTo(5.0);
        assertThat(gaugeValue(RoomType.COORDINATED, RoomStatus.FINALIZED)).isZero();

        when(roomRepository.countByRoomTypeAndStatus())
                .thenReturn(List.of(row(RoomType.FREE, RoomStatus.PLANNING, 3)));

        collector.refresh();

        assertThat(gaugeValue(RoomType.COORDINATED, RoomStatus.SURVEYING)).isZero();
        assertThat(gaugeValue(RoomType.COORDINATED, RoomStatus.PLANNING)).isZero();
        assertThat(gaugeValue(RoomType.FREE, RoomStatus.PLANNING)).isEqualTo(3.0);
    }

    @Test
    @DisplayName("DB 조회에 실패해도 예외를 던지지 않고 이전 지표 값을 유지한다")
    void keepsPreviousValuesWhenQueryFails() {
        when(roomRepository.countByRoomTypeAndStatus())
                .thenReturn(List.of(row(RoomType.COORDINATED, RoomStatus.PLANNING, 7)));
        collector.refresh();

        when(roomRepository.countByRoomTypeAndStatus())
                .thenThrow(new RuntimeException("db timeout"));
        collector.refresh();

        assertThat(gaugeValue(RoomType.COORDINATED, RoomStatus.PLANNING)).isEqualTo(7.0);
    }
}
