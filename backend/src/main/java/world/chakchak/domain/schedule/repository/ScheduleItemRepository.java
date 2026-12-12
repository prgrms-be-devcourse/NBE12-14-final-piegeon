package world.chakchak.domain.schedule.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import world.chakchak.domain.schedule.entity.ScheduleItem;

public interface ScheduleItemRepository extends JpaRepository<ScheduleItem, Long> {

    @EntityGraph(attributePaths = "placeCandidate")
    List<ScheduleItem> findAllByScheduleDay_Room_IdOrderBySortOrderAsc(Long roomId);

    @EntityGraph(attributePaths = "placeCandidate")
    List<ScheduleItem> findAllByScheduleDay_IdOrderBySortOrderAsc(Long scheduleDayId);

    boolean existsByPlaceCandidate_Id(Long placeCandidateId);

    @EntityGraph(attributePaths = {"scheduleDay", "placeCandidate"})
    Optional<ScheduleItem> findByIdAndScheduleDay_Room_Id(Long id, Long roomId);
}
