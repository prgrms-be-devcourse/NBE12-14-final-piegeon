package world.chakchak.domain.memo.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import world.chakchak.domain.memo.entity.MemoItem;

public interface MemoItemRepository extends JpaRepository<MemoItem, Long> {

    // 방의 메모 전부, 순서값 순 (메모 보드 조회). 메모 카테고리별로 나누는 것은 service가 한다. 쓴 멤버의 이름도 같이 가져온다
    @EntityGraph(attributePaths = "member.user")
    List<MemoItem> findAllByMemoCategory_Room_IdOrderBySortOrderAsc(Long roomId);

    // 메모 카테고리 하나의 메모 전부, 순서값 순 (이름 수정 응답)
    @EntityGraph(attributePaths = "member.user")
    List<MemoItem> findAllByMemoCategory_IdOrderBySortOrderAsc(Long memoCategoryId);

    // 메모 카테고리 안의 메모 수. 한도(메모 카테고리마다 50개) 확인에 쓴다
    long countByMemoCategory_Id(Long memoCategoryId);

    // 메모 카테고리의 마지막 메모. 새 순서값은 이것의 순서값 + 1000이다
    Optional<MemoItem> findTopByMemoCategory_IdOrderBySortOrderDesc(Long memoCategoryId);

    // 이 방의 메모 하나. 다른 방의 것이면 비어 있다
    Optional<MemoItem> findByIdAndMemoCategory_Room_Id(Long id, Long roomId);

    // 메모 카테고리를 지우기 전에 그 안의 메모를 한 번에 지운다. 외래 키 때문에 메모가 먼저다
    @Modifying(flushAutomatically = true)
    @Query("delete from MemoItem item where item.memoCategory.id = :memoCategoryId")
    int deleteAllByMemoCategoryId(@Param("memoCategoryId") Long memoCategoryId);
}
