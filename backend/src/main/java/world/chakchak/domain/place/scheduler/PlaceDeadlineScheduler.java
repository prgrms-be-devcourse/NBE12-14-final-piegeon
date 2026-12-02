package world.chakchak.domain.place.scheduler;

import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import world.chakchak.domain.place.service.PlaceDeadlineService;

/**
 * 장소 후보 투표 기한 만료 스케줄러. 매분 0초에 기한이 지난 후보의 미응답 멤버를 ABSTAIN으로 처리한다.
 *
 * <p>방마다 별도 트랜잭션으로 처리해, 한 방이 실패해도 다른 방은 처리된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlaceDeadlineScheduler {

    private final PlaceDeadlineService placeDeadlineService;

    @Scheduled(cron = "${app.scheduler.place-deadline-cron}", zone = "Asia/Seoul")
    public void processDueVotingDeadlines() {
        List<Long> roomIds;
        try {
            roomIds = placeDeadlineService.findRoomIdsWithDueCandidates();
        } catch (RuntimeException e) {
            log.error("장소 투표 기한 만료 대상 조회 실패", e);
            return;
        }
        for (Long roomId : roomIds) {
            try {
                placeDeadlineService.processRoomDeadlines(roomId);
            } catch (RuntimeException e) {
                log.error("장소 투표 기한 만료 처리 실패: roomId={}", roomId, e);
            }
        }
    }
}
