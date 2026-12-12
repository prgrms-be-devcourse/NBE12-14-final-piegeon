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

    @EntityGraph(attributePaths = "member.user")
    List<MemoItem> findAllByMemoCategory_Room_IdOrderBySortOrderAsc(Long roomId);

    @EntityGraph(attributePaths = "member.user")
    List<MemoItem> findAllByMemoCategory_IdOrderBySortOrderAsc(Long memoCategoryId);

    long countByMemoCategory_Id(Long memoCategoryId);

    Optional<MemoItem> findTopByMemoCategory_IdOrderBySortOrderDesc(Long memoCategoryId);

    Optional<MemoItem> findByIdAndMemoCategory_Room_Id(Long id, Long roomId);

    @Modifying(flushAutomatically = true)
    @Query("delete from MemoItem item where item.memoCategory.id = :memoCategoryId")
    int deleteAllByMemoCategoryId(@Param("memoCategoryId") Long memoCategoryId);
}
