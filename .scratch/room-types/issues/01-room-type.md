# 01: 방 종류를 정해서 방 만들기 (조율 방, 자유 방)

**What to build:** 방을 만들 때 방 종류를 정할 수 있고, 자유 방은 설문 없이 바로 계획 단계로 시작한다. 1순위인 자유 방까지만 다루고, 1인 방은 06에서 더한다.

**Blocked by:** 설계안 합의 (ERD 컬럼 이름, 마이그레이션 번호)

**Status:** ready-for-human

- [ ] `plan_room.room_type` 컬럼을 추가한다. 기존 방은 `COORDINATED`가 된다.
- [ ] `POST /api/rooms`의 `type`은 선택 값이고 없으면 `COORDINATED`다. 이 티켓에서 받는 값은 `COORDINATED`, `FREE`다.
- [ ] 조율 방은 `SURVEYING`과 의견 기한(생성 시각 + 3일)으로, 자유 방은 `PLANNING`과 의견 기한 없음으로 만들어진다.
- [ ] 방 만들기, 방 상세, 내 방 목록, 초대 미리보기 응답에 `type`이 있다.
- [ ] 합류 응답과 초대 미리보기의 `surveyRequired`는 조율 방이면서 `FINALIZED`가 아닐 때만 true다.
- [ ] 의견 기한이 없는 자유 방을 설문 마감 대상 조회와 방 정리 대상 조회가 고르지 않는다.
- [ ] 방 종류를 받지 않는 기존 테스트가 그대로 통과한다.
