package world.chakchak.domain.place.dto;

/**
 * INSUFFICIENT_RESPONDERS / MAJORITY_NOT_REACHED. 투표 기한이 지난 후보에서 가고 싶어요 수, 실제 응답자 수(WANT + NOPE),
 * 최소 필요 응답자 수(min(2, activeMemberCount)).
 */
public record MajorityNotReachedData(long wantCount, long respondedCount, long minResponders) {}
