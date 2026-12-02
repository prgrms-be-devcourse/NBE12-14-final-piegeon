package world.chakchak.domain.place.dto;

/** MAJORITY_NOT_REACHED. 투표 기한이 지난 후보에서 응답자 중 가고 싶어요 수와 실제 응답자 수(WANT + NOPE) */
public record MajorityNotReachedData(long wantCount, long respondedCount) {}
