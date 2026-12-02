package world.chakchak.domain.place;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import world.chakchak.domain.place.scheduler.PlaceDeadlineScheduler;
import world.chakchak.domain.place.service.PlaceDeadlineService;

@ExtendWith(MockitoExtension.class)
class PlaceDeadlineSchedulerTest {

    @Mock private PlaceDeadlineService placeDeadlineService;

    @InjectMocks private PlaceDeadlineScheduler scheduler;

    @Nested
    class Update {

        @Nested
        class Success {

            @Test
            @DisplayName("투표 기한이 지난 후보가 있는 방을 방마다 따로 처리한다")
            void processesEachRoom() {
                given(placeDeadlineService.findRoomIdsWithDueCandidates())
                        .willReturn(List.of(1L, 2L));

                scheduler.processDueVotingDeadlines();

                verify(placeDeadlineService).processRoomDeadlines(1L);
                verify(placeDeadlineService).processRoomDeadlines(2L);
            }

            @Test
            @DisplayName("대상 방이 없으면 아무 방도 처리하지 않는다")
            void doesNothingWithoutDueRooms() {
                given(placeDeadlineService.findRoomIdsWithDueCandidates()).willReturn(List.of());

                scheduler.processDueVotingDeadlines();

                verify(placeDeadlineService, never()).processRoomDeadlines(any());
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("한 방의 처리가 실패해도 다음 방을 계속 처리한다")
            void continuesAfterRoomFailure() {
                given(placeDeadlineService.findRoomIdsWithDueCandidates())
                        .willReturn(List.of(1L, 2L));
                willThrow(new IllegalStateException("실패"))
                        .given(placeDeadlineService)
                        .processRoomDeadlines(1L);

                scheduler.processDueVotingDeadlines();

                verify(placeDeadlineService).processRoomDeadlines(2L);
            }

            @Test
            @DisplayName("대상 조회가 실패해도 예외를 밖으로 던지지 않는다")
            void handlesQueryFailure() {
                given(placeDeadlineService.findRoomIdsWithDueCandidates())
                        .willThrow(new IllegalStateException("조회 실패"));

                scheduler.processDueVotingDeadlines();

                verify(placeDeadlineService, never()).processRoomDeadlines(any());
            }
        }
    }
}
