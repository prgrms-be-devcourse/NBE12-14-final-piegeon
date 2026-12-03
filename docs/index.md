# 착착 설계·의사결정 문서

착착은 여러 사람이 함께 여행을 계획하고 의견을 조율해 일정을 완성하는 그룹 여행 계획 서비스다. 이 사이트는 저장소의 `docs` 폴더를 그대로 보여 주며, 서비스를 만들며 무엇을 왜 골랐는지를 기록한다.

- 서비스: [chakchak.world](https://chakchak.world/)
- 저장소: [prgrms-be-devcourse/NBE12-14-final-piegeon](https://github.com/prgrms-be-devcourse/NBE12-14-final-piegeon)

## 의사결정 기록

주제 선정부터 합의 규칙, 백엔드 구성, 배포, 화면 디자인, 검증 방식까지 18개의 결정을 한 주제에 한 문서로 정리했다. 전체 목록과 결정이 이어진 흐름은 [의사결정 기록](decisions/README.md)에서 볼 수 있다.

## 아키텍처 결정 기록(ADR)

- [0001 방 활동 내역을 여러 도메인이 공유하는 영속 기록으로 관리](adr/0001-room-activity-history.md)
- [0002 방 종류를 방의 속성 하나로 두고, 조율 없는 방은 PLANNING 상태에 고정](adr/0002-room-types.md)

## 명세

- [방 활동 내역 공통 기록 명세](specs/room-activity-history.md)
- [방 초대 미리보기 및 합류 API 명세](specs/room-invite-apis.md)
- [방 목록 및 상세 조회 API 명세](specs/room-read-apis.md)

## 학습 가이드

- [착착 백엔드 코드 학습 가이드](guides/backend-study-guide.md)
