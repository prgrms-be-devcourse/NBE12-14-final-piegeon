package world.chakchak.domain.place.repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.entity.RoomType;

public interface PlaceCandidateRepository extends JpaRepository<PlaceCandidate, Long> {

    @EntityGraph(attributePaths = {"suggestedBy", "suggestedBy.user"})
    List<PlaceCandidate> findAllByRoom(Room room);

    long countByRoom(Room room);

    Optional<PlaceCandidate> findByRoomAndGooglePlaceId(Room room, String googlePlaceId);

    List<PlaceCandidate> findAllByRoom_IdAndGooglePlaceIdIn(
            Long roomId, Collection<String> googlePlaceIds);

    @Query("select candidate.id from PlaceCandidate candidate where candidate.id in :ids")
    List<Long> findExistingIds(@Param("ids") Collection<Long> ids);

    Optional<PlaceCandidate> findByIdAndRoom_Id(Long id, Long roomId);

    // 코멘트 저장 시 DB가 후보 행에 FK 공유 잠금을 걸므로, 삭제 시 배타 잠금으로 직렬화한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select candidate from PlaceCandidate candidate where candidate.id = :id")
    Optional<PlaceCandidate> findByIdForUpdate(@Param("id") Long id);

    @Query(
            """
            select distinct candidate.room.id
            from PlaceCandidate candidate
            where candidate.room.roomType = :roomType
              and candidate.room.status = :status
              and candidate.confirmedAt is null
              and candidate.deadlineProcessedAt is null
              and candidate.votingDeadlineAt is not null
              and candidate.votingDeadlineAt <= :now
            """)
    List<Long> findRoomIdsWithDueVotingDeadlines(
            @Param("roomType") RoomType roomType,
            @Param("status") RoomStatus status,
            @Param("now") LocalDateTime now);

    @Query(
            """
            select candidate
            from PlaceCandidate candidate
            where candidate.room.id = :roomId
              and candidate.confirmedAt is null
              and candidate.deadlineProcessedAt is null
              and candidate.votingDeadlineAt is not null
              and candidate.votingDeadlineAt <= :now
            order by candidate.votingDeadlineAt asc, candidate.id asc
            """)
    List<PlaceCandidate> findDueVotingDeadlinesByRoomId(
            @Param("roomId") Long roomId, @Param("now") LocalDateTime now);

    @Query(
            """
            select candidate
            from PlaceCandidate candidate
            where candidate.room.id = :roomId
              and candidate.confirmedAt is null
              and candidate.deadlineProcessedAt is null
              and candidate.votingDeadlineAt is not null
            """)
    List<PlaceCandidate> findUnprocessedWithVotingDeadlineByRoomId(@Param("roomId") Long roomId);
}
