package world.chakchak.domain.schedule.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import world.chakchak.domain.schedule.entity.ScheduleItem;

public interface ScheduleItemRepository extends JpaRepository<ScheduleItem, Long> {

    // 방의 블록 전부, 순서값 순 (B-01). 장소 이름·주소도 같이 가져와서 블록마다 장소를 따로 조회하지 않는다
    @EntityGraph(attributePaths = "placeCandidate")
    List<ScheduleItem> findAllByScheduleDay_Room_IdOrderBySortOrderAsc(Long roomId);

    // 그날의 블록 전부, 순서값 순 (B-02). 개수 확인, 순서값 계산, 응답에 같이 쓴다
    @EntityGraph(attributePaths = "placeCandidate")
    List<ScheduleItem> findAllByScheduleDay_IdOrderBySortOrderAsc(Long scheduleDayId);

    // 이 장소를 가리키는 블록이 하나라도 있는지. 장소를 지우기 전에 본다 (P-07, 조율 방이 아닌 방)
    boolean existsByPlaceCandidate_Id(Long placeCandidateId);

    // 이 방의 블록 하나. 다른 방의 블록이면 비어 있다 (블록 이동). 날도 같이 가져온다
    @EntityGraph(attributePaths = {"scheduleDay", "placeCandidate"})
    Optional<ScheduleItem> findByIdAndScheduleDay_Room_Id(Long id, Long roomId);
}
