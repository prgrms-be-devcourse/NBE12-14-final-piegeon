# 착착 의사결정 기록

여행 계획 협업 서비스 착착(Chak-Chak)을 설계·구현·배포·검증하며 내린 주요 결정을 한 주제에 한 문서로 정리한 모음이다. 각 문서는 결론을 첫 문단에 두고 배경, 검토한 선택지, 고른 이유, 이후 바뀐 점 순서로 기록한다.

## 함께 볼 저장소 문서

- 프로젝트 소개와 시스템 아키텍처: [README.md](../../README.md)
- 도메인 용어 사전: [GLOSSARY.md](../../GLOSSARY.md)
- 아키텍처 결정 기록(ADR): [0001 방 활동 내역 영속 관리](../adr/0001-room-activity-history.md), [0002 방 종류와 PLANNING 상태 고정](../adr/0002-room-types.md)
- 방 요약 조회 대용량 성능 분석: [backend/performance/room-summary/REPORT.md](../../backend/performance/room-summary/REPORT.md)
- 백엔드 핵심 구조 학습 가이드: [docs/guides/backend-study-guide.md](../guides/backend-study-guide.md)

## 전체 목록

| 번호 | 날짜 | 결정 요약 | 문서 |
| :--- | :--- | :--- | :--- |
| 01 | 2026-11-03 | 비접속 변경 요약과 사전 설문·장소 합의를 중심으로 한 그룹 여행 계획 서비스를 주제로 정한다 | [01-topic-selection.md](01-topic-selection.md) |
| 02 | 2026-11-03 ~ 11-18 | 조율 방의 합의는 전원 동의를 원칙으로 두고, 단계별 기한과 마감 규칙으로 교착을 막는다 | [02-consensus-rules.md](02-consensus-rules.md) |
| 03 | 2026-11-12 | 백엔드는 Spring Boot 4.1과 세션 JDBC·Flyway로 구성하고 단일 서버에 불필요한 인프라를 뺀다 | [03-backend-foundation.md](03-backend-foundation.md) |
| 04 | 2026-11-12 ~ | 실시간 변경 전파는 WebSocket 대신 SSE를 쓰고, 커밋 뒤 전송과 200건 재생으로 정합성을 지킨다 | [04-realtime-sse.md](04-realtime-sse.md) |
| 05 | 2026-11 ~ | 장소 후보 등록은 외부 Google 호출을 트랜잭션 밖으로 빼고, 호출 전에 권한·한도·중복을 먼저 검사한다 | [05-place-register-transaction.md](05-place-register-transaction.md) |
| 06 | 2026-11 ~ | 인증·방 생성·외부 API 호출에 Bucket4j와 Caffeine 메모리 기반 호출 제한을 건다 | [06-api-rate-limiting.md](06-api-rate-limiting.md) |
| 07 | 2026-11 ~ | 단일 EC2와 프라이빗 RDS 위에 GitHub Actions OIDC·S3·SSM 무키 배포를 구성한다 | [07-deployment-architecture.md](07-deployment-architecture.md) |
| 08 | 2026-11 ~ | 운영용 Google API 키를 로컬 개발용 키와 분리하고 호출 범위·상한·알림을 건다 | [08-google-api-key-separation.md](08-google-api-key-separation.md) |
| 09 | 2026-11 ~ | 기능 브랜치는 dev로 squash merge하고, dev에서 main으로는 merge commit을 유지한다 | [09-branch-merge-strategy.md](09-branch-merge-strategy.md) |
| 10 | 2026-11-27 ~ 11-30 | 조율 방 외에 자유 방을 추가하되, 1인 방은 따로 두지 않고 자유 방으로 흡수한다 | [10-room-types.md](10-room-types.md) |
| 11 | 2026-11-30 | E2E 테스트의 핵심 흐름은 실제 백엔드를 띄우고 외부 Google 호출만 가짜로 바꾼다 | [11-e2e-test-scope.md](11-e2e-test-scope.md) |
| 12 | 2026-11-18 ~ 11-29 | 화면 디자인은 흰·검 바탕에 분홍 한 색을 강조로 두고, 티켓과 메모지 시각 언어로 정리한다 | [12-design-direction.md](12-design-direction.md) |
| 13 | 2026-11-27 | 일정 화면은 세로 시간 흐름과 전체 보기를 두고, 프론트 버전 비교와 Maps Embed를 적용한다 | [13-schedule-screen.md](13-schedule-screen.md) |
| 14 | 2026-11-27 | 새 소식 화면은 활동 기록을 세 구역으로 나누고, 같은 사람의 연속 행동을 한 줄로 묶는다 | [14-news-screen.md](14-news-screen.md) |
| 15 | 2026-11-27 ~ 11-29 | 네 모델 교차 리뷰로 99건의 결함을 정리하고, 우선순위가 높은 6건을 주제별 PR로 먼저 고친다 | [15-multi-model-cross-review.md](15-multi-model-cross-review.md) |
| 16 | 2026-12-01 | Google Place Photos API 호출을 전면 제거하고, 무료 범위의 지도 링크와 한글 분류명으로 바꾼다 | [16-place-photos-to-maps-link.md](16-place-photos-to-maps-link.md) |
| 17 | 2026-12-02 | 조율 방 장소 후보에 동적 응답 기한과 미응답 처리를 두고, 기한 뒤에는 최소 2명 응답자 과반수로 확정한다 | [17-place-voting-deadline-and-majority.md](17-place-voting-deadline-and-majority.md) |
| 18 | 2026-12-02 | 최종 통합 QA에서 찾은 수정 사항은 한 번에 올리지 않고 도메인별 10개 PR로 나눠 검증·반영한다 | [18-final-qa-and-pr-splitting.md](18-final-qa-and-pr-splitting.md) |
| 19 | 2026-12-12 | 운영 안정성 설정을 보강하고 Google Places 서버 전역 호출 상한 가드를 둔다 | [19-ops-stability-and-places-quota.md](19-ops-stability-and-places-quota.md) |
| 20 | 2026-12-12 | SSE 전파를 포트-어댑터로 분리해 단일 서버 기본값은 유지하고 다중 WAS는 Redis Pub/Sub으로 확장한다 | [20-sse-multi-was-broadcaster.md](20-sse-multi-was-broadcaster.md) |
| 21 | 2026-12-12 | 회원가입 이메일 인증과 Google OAuth를 도입하되 계정 자동 병합을 금지하고 복구 흐름을 제공한다 | [21-email-verification-oauth-and-recovery.md](21-email-verification-oauth-and-recovery.md) |
| 22 | 2026-12-12 | 전면 헥사고날 전환 대신 도메인 패키지형 레이어드와 외부 의존성 선택적 포트-어댑터를 유지한다 | [22-layered-with-selective-ports.md](22-layered-with-selective-ports.md) |

## 결정이 이어진 흐름

기획과 합의 규칙의 출발점은 8개 후보 투표로 정한 그룹 여행 협업 주제와, 기존 여행 앱과 차별화하기 위해 잡은 비접속 변경 요약·사전 설문 조율·장소 합의라는 세 가지 축이었다(01장). 이를 설문·안건·장소·일정의 전원 동의 규칙과 단계별 마감 기한으로 구체화했지만(02장), 실제 사용 흐름을 점검하면서 모든 여행에 전원 합의가 필요하지는 않다는 점과 무응답으로 인한 교착이 드러났다. 이에 조율 절차가 없는 자유 방을 분리해 1인 여행까지 흡수했고(10장), 조율 방의 장소 후보에는 동적 응답 기한과 미응답 처리 뒤 최소 2명 응답자 과반수 확정 규칙을 더해 합의를 끝까지 밀고 나갈 수 있게 했다(17장).

백엔드와 인프라는 서버 한 대 규모에서 관리 복잡도를 줄이는 방향으로 일관되게 선택했다. Spring Boot 4.1과 세션 JDBC·Flyway를 택하고 Redis·WebSocket·JWT를 덜어 낸 기반 위에서(03장), 실시간 전파는 HTTP 세션 쿠키가 그대로 붙는 SSE와 커밋 뒤 200건 재생으로 풀었고(04장), 호출 제한은 서버 메모리 버킷으로 구현했다(06장). 같은 전제 아래 단일 EC2·프라이빗 RDS에 OIDC·S3·SSM 무키 배포 파이프라인을 얹고(07장), 기능 브랜치와 릴리스 브랜치의 병합 방식을 분리해 배포 충돌을 막았다(09장).

유료 외부 API인 Google Places는 비용과 DB 잠금 위험을 단계적으로 줄여 나갔다. 먼저 장소 등록의 외부 호출을 `TransactionTemplate`으로 트랜잭션 밖으로 빼고 호출 전 권한·한도·중복을 먼저 검사했으며(05장), 운영 키를 개발 키와 분리해 호출 범위와 상한을 걸었다(08장). 화면 단계에서 목록 사진을 빼고 상세에서만 보여 주려던 절충안(12장)은 발표·시연 구간의 무료 한도 계산을 거쳐 Place Photos 호출을 전면 제거하고 무료 범위의 Google 지도 링크와 한글 분류명으로 전환하는 결정으로 마무리했다(16장).

화면과 검증 체계도 실제 사용성과 경계면 결함을 줄이는 방향으로 함께 다듬었다. 흰·검 바탕과 분홍 한 색, 티켓·메모지 시각 언어를 확정하고(12장), 일정 화면은 세로 시간 흐름·프론트 동시 편집 감지·Maps Embed로(13장), 새 소식 화면은 세 구역과 10분 단위 연속 행동 묶음으로 정리했다(14장). 품질 검증은 네 모델 교차 리뷰로 시급한 결함 6건을 주제별 PR로 먼저 해결한 뒤(15장), 실제 백엔드와 가짜 Google 구현체를 쓰는 Playwright E2E 전략을 세워(11장) 배포 전 최종 통합 QA에서 찾은 수정 사항을 10개 PR로 나눠 검증·반영했다(18장).

운영 유지보수 단계에서는 실서비스 내구성과 확장성, 인증 완성도를 보강했다. 스케줄러 스레드 풀·SSE 우아한 종료·미사용 이미지 정리·RDS 자동 백업·Google Places 서버 전역 호출 상한 가드로 운영 기본 방어선을 세웠고(19장), 단일 서버 전제로 두었던 SSE 전파(04장)는 `RoomEventBroadcaster` 포트-어댑터로 분리해 기본 인메모리 운영과 다중 WAS Redis Pub/Sub 확장을 모두 수용하게 했다(20장). 인증은 무료 범위의 Gmail SMTP 이메일 인증과 Google OAuth 2.0, 마스킹 이메일·비밀번호 복구를 도입하되 계정 자동 병합을 금지해 교차 가입·로그인 충돌을 원천 차단했고(21장), 이렇게 외부 연동이 네 축으로 늘어난 시점에도 전면 헥사고날 전환 대신 도메인 패키지형 레이어드와 외부 I/O 선택적 포트-어댑터 전략을 유지하기로 기준을 정리했다(22장).
