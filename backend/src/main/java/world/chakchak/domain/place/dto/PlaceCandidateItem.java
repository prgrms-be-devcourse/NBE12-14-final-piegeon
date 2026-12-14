package world.chakchak.domain.place.dto;

import java.time.LocalDateTime;
import java.util.List;

public record PlaceCandidateItem(
        Long placeId,
        String googlePlaceId,
        String name,
        String address,
        String placeType,
        PlaceDetailResponse.CategoryLabel category,
        PlaceStage stage,
        long agreeCount,
        List<MemberRef> agreedBy,
        long nopeCount,
        List<MemberRef> nopedBy,
        MemberRef suggestedBy,
        LocalDateTime confirmedAt,
        long abstainCount,
        LocalDateTime votingDeadlineAt,
        LocalDateTime deadlineProcessedAt,
        boolean canConfirm,
        long commentCount) {}
