package world.chakchak.domain.place.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.global.entity.BaseEntity;

@Entity
@Table(name = "place_reaction")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlaceReaction extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "place_candidate_id", nullable = false)
    private PlaceCandidate placeCandidate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_member_id", nullable = false)
    private RoomMember member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PlaceReactionType reaction;

    private PlaceReaction(
            PlaceCandidate placeCandidate, RoomMember member, PlaceReactionType reaction) {
        this.placeCandidate = placeCandidate;
        this.member = member;
        this.reaction = reaction;
    }

    public static PlaceReaction create(
            PlaceCandidate placeCandidate, RoomMember member, PlaceReactionType reaction) {
        return new PlaceReaction(placeCandidate, member, reaction);
    }

    public void change(PlaceReactionType reaction) {
        this.reaction = reaction;
    }

    public boolean isWant() {
        return reaction == PlaceReactionType.WANT;
    }
}
