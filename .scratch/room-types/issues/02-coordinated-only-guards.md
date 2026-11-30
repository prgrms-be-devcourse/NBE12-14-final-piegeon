# 02: 조율 방 전용 기능을 다른 방 종류에서 거부하기

**What to build:** 자유 방과 1인 방에서는 설문 제출, 자유 안건 만들기, 최종 확정 열기가 거부된다. 주소를 직접 불러도 방이 잠기거나 안건이 생기지 않는다.

**Blocked by:** 01

**Status:** ready-for-human

- [ ] 조율 방이 아닌 방에서 `POST /api/rooms/{roomId}/final-review`를 요청하면 `409 ROOM_TYPE_NOT_SUPPORTED`이고 방 상태는 `PLANNING` 그대로다.
- [ ] 조율 방이 아닌 방에서 자유 안건 만들기를 요청하면 `409 ROOM_TYPE_NOT_SUPPORTED`이고 안건이 생기지 않는다.
- [ ] 조율 방이 아닌 방에서 설문 제출을 요청하면 `409 ROOM_TYPE_NOT_SUPPORTED`이고 설문 응답이 저장되지 않는다.
- [ ] 조율 방의 설문, 안건, 최종 확정 테스트가 그대로 통과한다.
