package world.chakchak.domain.memo.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import world.chakchak.domain.memo.entity.MemoCategory;

public interface MemoCategoryRepository extends JpaRepository<MemoCategory, Long> {

    @EntityGraph(attributePaths = "member.user")
    List<MemoCategory> findAllByRoom_IdOrderBySortOrderAsc(Long roomId);

    long countByRoom_Id(Long roomId);

    Optional<MemoCategory> findTopByRoom_IdOrderBySortOrderDesc(Long roomId);

    Optional<MemoCategory> findByIdAndRoom_Id(Long id, Long roomId);
}
