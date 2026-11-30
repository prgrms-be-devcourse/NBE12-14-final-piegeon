package world.chakchak.domain.schedule.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.schedule.entity.ScheduleDay;
import world.chakchak.domain.schedule.repository.ScheduleDayRepository;
import world.chakchak.domain.schedule.repository.ScheduleItemRepository;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScheduleDayService {

    private final ScheduleDayRepository scheduleDayRepository;
    private final ScheduleItemRepository scheduleItemRepository;

    @Transactional
    public void createForTrip(Room room) {
        int tripDays =
                Math.toIntExact(
                        room.getEndDate().toEpochDay() - room.getStartDate().toEpochDay() + 1);
        for (int dayIndex = 1; dayIndex <= tripDays; dayIndex++) {
            scheduleDayRepository.save(ScheduleDay.create(room, dayIndex));
        }
    }

    /**
     * 이 장소가 일정 블록에 들어 있는지. 장소를 지우기 전에 장소 서비스가 부른다.
     *
     * <p>ScheduleBoardService는 이미 장소 서비스를 쓰고 있어서, 장소 서비스가 그쪽을 부르면 서로 물린다. 그래서 여기에 둔다.
     */
    public boolean isPlaceInSchedule(Long placeCandidateId) {
        return scheduleItemRepository.existsByPlaceCandidate_Id(placeCandidateId);
    }
}
