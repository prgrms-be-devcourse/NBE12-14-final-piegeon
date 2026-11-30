package world.chakchak.domain.memo.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import world.chakchak.domain.memo.entity.MemoCategory;

public interface MemoCategoryRepository extends JpaRepository<MemoCategory, Long> {

    // 방의 메모 카테고리 전부, 순서값 순 (메모 보드 조회). 만든 멤버의 이름도 같이 가져온다
    @EntityGraph(attributePaths = "member.user")
    List<MemoCategory> findAllByRoom_IdOrderBySortOrderAsc(Long roomId);

    // 방의 메모 카테고리 수. 한도(방마다 10개) 확인에 쓴다
    long countByRoom_Id(Long roomId);

    // 방의 마지막 메모 카테고리. 새 순서값은 이것의 순서값 + 1000이다
    Optional<MemoCategory> findTopByRoom_IdOrderBySortOrderDesc(Long roomId);

    // 이 방의 메모 카테고리 하나. 다른 방의 것이면 비어 있다
    Optional<MemoCategory> findByIdAndRoom_Id(Long id, Long roomId);
}
