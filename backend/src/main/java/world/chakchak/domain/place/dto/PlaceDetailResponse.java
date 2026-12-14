package world.chakchak.domain.place.dto;

import java.time.LocalDateTime;
import java.util.List;
import world.chakchak.domain.place.entity.PlaceReactionType;

public record PlaceDetailResponse(
        Long placeId,
        String googlePlaceId,
        String name,
        CategoryLabel category,
        String address,
        String googleMapsUrl,
        PlaceStage stage,
        long agreeCount,
        long activeMemberCount,
        MemberRef suggestedBy,
        LocalDateTime registeredAt,
        LocalDateTime confirmedAt,
        List<MemberReaction> reactions,
        long commentCount,
        long abstainCount,
        LocalDateTime votingDeadlineAt,
        LocalDateTime deadlineProcessedAt,
        boolean canConfirm) {

    public record MemberReaction(Long memberId, String name, ReactionLabel reaction) {}

    public record CategoryLabel(PlaceCategory value, String label) {

        public static CategoryLabel of(PlaceCategory category) {
            return category == null ? null : new CategoryLabel(category, category.getLabel());
        }
    }

    public record ReactionLabel(PlaceReactionType value, String label) {

        public static ReactionLabel of(PlaceReactionType type) {
            return new ReactionLabel(type, type.getLabel());
        }
    }
}
