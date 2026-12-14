package world.chakchak.domain.place.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.entity.PlaceReaction;
import world.chakchak.domain.place.entity.PlaceReactionType;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;

public interface PlaceReactionRepository extends JpaRepository<PlaceReaction, Long> {

    // 퇴장 정리 누락 시에도 나간 멤버의 반응이 합의 계산에 섞이지 않도록 leftAt is null을 방어적으로 포함한다.
    @EntityGraph(attributePaths = {"member", "member.user"})
    List<PlaceReaction> findAllByPlaceCandidate_RoomAndReactionAndMember_LeftAtIsNull(
            Room room, PlaceReactionType reaction);

    @Modifying
    @Query("delete from PlaceReaction reaction where reaction.member.id = :memberId")
    int deleteAllByMemberId(@Param("memberId") Long memberId);

    List<PlaceReaction> findAllByPlaceCandidate(PlaceCandidate placeCandidate);

    Optional<PlaceReaction> findByPlaceCandidateAndMember(
            PlaceCandidate placeCandidate, RoomMember member);

    long countByPlaceCandidateAndReactionAndMember_LeftAtIsNull(
            PlaceCandidate placeCandidate, PlaceReactionType reaction);

    @Modifying
    @Query("delete from PlaceReaction reaction where reaction.placeCandidate = :placeCandidate")
    int deleteAllByPlaceCandidate(@Param("placeCandidate") PlaceCandidate placeCandidate);

    @Query(
            """
            select reaction.placeCandidate.id as placeId, count(reaction) as count
            from PlaceReaction reaction
            where reaction.placeCandidate.room = :room
              and reaction.reaction = :reaction
              and reaction.member.leftAt is null
            group by reaction.placeCandidate.id
            """)
    List<PlaceReactionCount> countActiveByRoomAndReaction(
            @Param("room") Room room, @Param("reaction") PlaceReactionType reaction);

    List<PlaceReaction> findAllByPlaceCandidateIn(Collection<PlaceCandidate> placeCandidates);

    interface PlaceReactionCount {
        Long getPlaceId();

        long getCount();
    }
}
