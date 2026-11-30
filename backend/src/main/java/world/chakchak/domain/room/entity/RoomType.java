package world.chakchak.domain.room.entity;

/**
 * 방 종류. 방을 만들 때 정하고 바꾸지 않는다. (ADR 0002)
 *
 * <p>규칙은 "조율 방인가"로만 갈린다. 조율 방이 아닌 방은 설문·안건·최종 확정 없이 장소와 일정을 바로 짠다.
 */
public enum RoomType {
    // 조율 방: 설문, 안건 투표, 장소 전원 동의, 최종 확정 투표를 거친다
    COORDINATED,
    // 자유 방: 설문과 투표 없이 장소와 일정을 바로 짠다
    FREE
}
