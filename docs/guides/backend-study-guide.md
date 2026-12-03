# 착착(Chak-Chak) 백엔드 코드 학습 가이드

> [!TIP]
> **200여 개 파일을 처음부터 다 읽을 필요는 없습니다.**
> 이 프로젝트는 계층 규칙과 동시성 패턴이 일관적이어서, **핵심 25개 안팎의 파일**만 제대로 이해하면 나머지 파일(DTO, Repository, ErrorCode 등)은 자연스럽게 따라옵니다.

---

## 0. 추천 학습 순서

| 단계 | 목표 | 소요 시간 | 집중할 곳 |
| :--- | :--- | :--- | :--- |
| **1단계: 큰 그림** | 요청 흐름, 방 종류·상태 전이, ERD 파악 | 20분 | 1장 ~ 2장 |
| **2단계: 입구와 규칙** | 인증/세션, 예외처리, RateLimit, 방 생명주기 | 30분 | 3장 (Ch.1 ~ Ch.2) |
| **3단계: 핵심 도메인** | 설문→안건→장소→일정·메모→최종확정 흐름 파악 | 60분 | 3장 (Ch.3 ~ Ch.5) |
| **4단계: 고급 장치** | SSE 실시간 전파, 동시성 락, 기한 스케줄러 | 40분 | 3장 (Ch.6 ~ Ch.7) |
| **5단계: 내 것 만들기** | 자가점검 Q&A + 코드 추적 실습 수행 | 30분 | 4장 ~ 5장 |

---

## 1. 전체 아키텍처와 여행방 상태 머신

### 1-1. 요청 하나가 처리되는 전체 파이프라인

모든 API 요청은 아래의 고정된 파이프라인을 통과합니다.

```mermaid
flowchart LR
    Client["Client (Browser)"] --> Security["SecurityFilterChain (Session JDBC)"]
    Security --> RateLimit["RateLimitInterceptor (Bucket4j + Caffeine)"]
    RateLimit --> Controller["Controller (@Valid, @AuthenticationPrincipal)"]
    Controller --> Service["Service (@Transactional, Room Lock)"]
    Service --> Entity["Entity (상태 전이 & 도메인 규칙)"]
    Service --> Repo["Repository (Spring Data JPA / MySQL)"]
    Service --> Event["ChangeLogService / ApplicationEventPublisher"]
    Event -- "AFTER_COMMIT" --> SSE["ChangeLogStreamListener -> SseEmitter"]
    Controller -. "BusinessException" .-> Advice["GlobalExceptionHandler (ApiResponse)"]
```

먼저 프로젝트의 개발 규칙 2개를 훑어 두면 코드를 읽을 때 의문이 절반으로 줄어듭니다.
- [code.md](../../backend/.claude/rules/code.md) — 계층 규칙, `Clock` 주입, `open-in-view: false`, `getActiveMember` 권한 검사
- [api.md](../../backend/.claude/rules/api.md) — `ApiResponse` 공통 포맷, `BusinessException`, 도메인별 `ErrorCode`

---

### 1-2. 이 프로젝트의 중심축: `RoomType`과 `RoomStatus` 상태 머신

여행방은 생성 시 **조율 방(`COORDINATED`)**과 **자유 방(`FREE`)** 중 하나를 가집니다([ADR 0002](../adr/0002-room-types.md)).
자유 방은 설문·안건·최종 확정 없이 `PLANNING` 상태로 시작해 `PLANNING`에 머물며 메모 보드와 즉시 확정 장소를 씁니다. 조율 방은 아래 상태 머신을 따라 진행되며, 상태 전이 로직은 [Room.java](../../backend/src/main/java/world/chakchak/domain/room/entity/Room.java)에 모여 있습니다.

```mermaid
stateDiagram-v2
    [*] --> SURVEYING : "조율 방 생성 (opinionDeadlineAt = min(+3일, 출발일 00#58;00))"
    [*] --> PLANNING : "자유 방 생성 (PLANNING 고정, 메모 보드 사용)"
    SURVEYING --> PLANNING : "예산/숙소/이동강도 3항목 모두 RESOLVED"
    SURVEYING --> EXPIRED : "마감 시 응답 0건 OR 출발일 00#58;00 최종 집계 미해결"
    PLANNING --> REVIEWING : "최종 확정 투표 열기 (조율 방 전용, 보드 잠금)"
    PLANNING --> EXPIRED : "출발일 00#58;00까지 미확정 (조율 방)"
    REVIEWING --> FINALIZED : "최종 확정 만장일치 동의 (또는 출발일 00#58;00 무반대)"
    REVIEWING --> PLANNING : "반대 표 1표 이상 OR 투표 미결(EXPIRED)"
    FINALIZED --> [*] : "읽기 전용 (모든 수정 불가, 여행 종료 14일 뒤 삭제 정리)"
    EXPIRED --> [*] : "읽기 전용 (설문 응답 0건이면 의견 마감 7일 뒤, 그 밖에는 여행 종료 14일 뒤 삭제 정리)"
```

---

## 2. 데이터 모델(ERD) 한눈에 보기

DB 스키마는 Flyway 마이그레이션(`V1`~`V28`)으로 관리되며 `ddl-auto: validate`로 엔티티와 검증합니다.

```mermaid
erDiagram
    USER ||--o{ PLAN_ROOM_MEMBER : "참여"
    PLAN_ROOM ||--o{ PLAN_ROOM_MEMBER : "소속 멤버"
    PLAN_ROOM_MEMBER ||--o| SURVEY_RESPONSE : "설문 응답 (1인 1건)"

    PLAN_ROOM ||--o{ AGENDA_ITEM : "투표 안건"
    AGENDA_ITEM ||--o{ AGENDA_OPTION : "선택지"
    AGENDA_ITEM ||--o{ VOTE : "투표"
    AGENDA_OPTION ||--o{ VOTE : "득표"

    PLAN_ROOM ||--o{ PLACE_CANDIDATE : "장소 후보"
    PLACE_CANDIDATE ||--o{ PLACE_REACTION : "WANT / NOPE / ABSTAIN 반응"

    PLAN_ROOM ||--o{ SCHEDULE_DAY : "일차 (version 관리)"
    SCHEDULE_DAY ||--o{ SCHEDULE_ITEM : "일정 블록 (sort_order)"
    PLACE_CANDIDATE ||--o{ SCHEDULE_ITEM : "배치된 확정 장소"

    PLAN_ROOM ||--o{ MEMO_CATEGORY : "메모 카테고리 (자유 방)"
    MEMO_CATEGORY ||--o{ MEMO_ITEM : "메모 항목 (sort_order)"

    AGENDA_ITEM ||--o{ COMMENT : "안건 코멘트"
    PLACE_CANDIDATE ||--o{ COMMENT : "장소 코멘트"
    PLAN_ROOM ||--o{ CHANGE_LOG : "방 변경 이력 (SSE activity)"
```

> [!NOTE]
> **주의해서 볼 DB 구조 1가지: 순환 외래키 (`agenda_item ↔ agenda_option`)**
> `agenda_option`은 `agenda_item`을 참조하고, `agenda_item.resolved_option_id`는 결정된 `agenda_option`을 다시 참조합니다(`V13` 마이그레이션).
> - 그래서 엔티티([AgendaItem.java](../../backend/src/main/java/world/chakchak/domain/agenda/entity/AgendaItem.java))는 순환 객체 참조를 피하려고 `resolvedOptionId`를 `Long`으로 보관합니다.
> - 방 삭제 시([RoomCleanupService.java](../../backend/src/main/java/world/chakchak/domain/room/service/RoomCleanupService.java))에도 `resolved_option_id = null`로 먼저 끊은 뒤 삭제합니다.

---

## 3. 도메인별 심층 해설

### Chapter 1. 인증과 공통 인프라 (`auth`, `user`, `global`)

**읽어야 할 파일**
- [SecurityConfig.java](../../backend/src/main/java/world/chakchak/global/config/SecurityConfig.java)
- [AuthController.java](../../backend/src/main/java/world/chakchak/domain/auth/controller/AuthController.java) / [AuthService.java](../../backend/src/main/java/world/chakchak/domain/auth/service/AuthService.java)
- [SessionAuthenticator.java](../../backend/src/main/java/world/chakchak/global/security/SessionAuthenticator.java)
- [RateLimitInterceptor.java](../../backend/src/main/java/world/chakchak/global/ratelimit/RateLimitInterceptor.java)
- [GlobalExceptionHandler.java](../../backend/src/main/java/world/chakchak/global/error/GlobalExceptionHandler.java)

**핵심 설계 포인트**
1. **세션 기반 JSON API 인증**: `formLogin`, `httpBasic`, `logout`을 끄고 `AuthController`가 직접 처리합니다. 세션은 `SPRING_SESSION` 테이블에 JDBC로 저장됩니다(유효기간 14일).
2. **웹 의존성 격리**: `AuthService`는 `HttpServletRequest`나 세션을 전혀 모릅니다. 비밀번호 검증만 수행하고, 실제 세션 저장과 세션 ID 재발급(`request.changeSessionId()`, 세션 고정 공격 방어)은 `Controller`가 `SessionAuthenticator`를 통해 처리합니다.
3. **비로그인 요청의 세션 폭발 방지**: `SecurityConfig`에서 `.requestCache(new NullRequestCache())`를 설정해 401 응답 시 `SPRING_SESSION`에 불필요한 빈 세션 행이 쌓이지 않도록 막았습니다.
4. **로그아웃 시 SSE 정리**: `AuthController.logout()`에서 로그아웃하는 사용자의 열려 있는 SSE 연결(`closeConnectionsForUser`)을 즉시 끊습니다.
5. **요청 제한(Rate Limit)**: `@RateLimit` 어노테이션과 `RateLimitInterceptor`가 Security 필터 직후, Controller 직전에 동작해 IP별 또는 USER별 토큰 버킷(Bucket4j + Caffeine 캐시)으로 과도한 요청을 429(`Retry-After`)로 차단합니다.

---

### Chapter 2. 여행방 생성·참여·퇴장·요약 (`room`)

**읽어야 할 파일**
- [Room.java](../../backend/src/main/java/world/chakchak/domain/room/entity/Room.java)
- [RoomService.java](../../backend/src/main/java/world/chakchak/domain/room/service/RoomService.java)
- [RoomLeaveService.java](../../backend/src/main/java/world/chakchak/domain/room/service/RoomLeaveService.java)
- [RoomSummaryService.java](../../backend/src/main/java/world/chakchak/domain/room/service/RoomSummaryService.java)
- [RoomCleanupService.java](../../backend/src/main/java/world/chakchak/domain/room/service/RoomCleanupService.java)

**핵심 설계 포인트**
1. **방 퇴장(`RoomLeaveService.leave`)은 여러 도메인이 얽히는 오케스트레이션 지점**입니다. 코드 순서 하나하나에 이유가 있습니다.
   - `RoomMemberLeftEvent`를 `recordMemberLeft`보다 먼저 발행해야, 커밋 후 나간 멤버의 SSE 연결이 먼저 닫히고 뒤이어 생기는 퇴장·안건·설문 알림이 방금 나간 멤버에게 전송되지 않습니다.
   - `agendaService.memberLeft()`를 `openSurveyAgendas()`보다 먼저 실행해야, 방금 새로 열린 1회차 안건에서 나간 멤버를 자격자로 착각해 `totalVoter`를 한 번 더 깎지 않습니다.
2. **순환 의존 방지 (DIP 패턴)**: `room` 도메인의 `RoomSummaryService`는 미투표 안건을 조회해야 하지만 `agenda`가 이미 `room`에 의존합니다. 그래서 `room` 패키지에 [UnvotedAgendaProvider.java](../../backend/src/main/java/world/chakchak/domain/room/service/UnvotedAgendaProvider.java) 인터페이스를 두고, `agenda` 패키지의 [UnvotedAgendaFinder.java](../../backend/src/main/java/world/chakchak/domain/agenda/service/UnvotedAgendaFinder.java)가 구현해 의존 방향을 역전시켰습니다.
3. **방 정리 조건**: 응답 0건 만료 방 정리는 `status = EXPIRED`인 방만 대상으로 삼아, 설문 응답자가 모두 나간 활성 방이 잘못 삭제되는 일을 막습니다. 자유 방은 의견 기한이 없어 여행 종료 14일 뒤 정리 규칙으로만 삭제됩니다.

---

### Chapter 3. 설문 & 안건 투표 (`survey`, `agenda`)

비즈니스 규칙이 가장 밀도 높게 모여 있는 구간입니다.

**읽어야 할 파일**
- [SurveySubmitService.java](../../backend/src/main/java/world/chakchak/domain/survey/service/SurveySubmitService.java)
- [AgendaItem.java](../../backend/src/main/java/world/chakchak/domain/agenda/entity/AgendaItem.java)
- [AgendaService.java](../../backend/src/main/java/world/chakchak/domain/agenda/service/AgendaService.java)
- [AgendaChangePublisher.java](../../backend/src/main/java/world/chakchak/domain/agenda/service/AgendaChangePublisher.java)

**핵심 흐름 4단계**
1. **설문 마감 조건 (`Room.closeSurveyIfReady`)**:
   - 조건 A: 활동 멤버 전원이 제출함
   - 조건 B: 의견 마감 시각(`opinionDeadlineAt`, `min(생성 + 3일, 출발일 00:00)`)이 지났고 제출이 1건 이상(0건이면 방이 `EXPIRED`로 전환)
   - 마감 트리거 경로는 3곳: 마지막 멤버 설문 제출(`SurveySubmitService`), 미제출 멤버 퇴장(`RoomLeaveService`), 마감 스케줄러(`SurveyDeadlineService`).
2. **설문 마감 → 1회차 안건 자동 생성 (`AgendaService.openSurveyAgendas`)**:
   - `BUDGET`, `STAY`, `PACE` 3개 주제의 1회차 안건을 엽니다(기한 4일, 출발일 00:00 상한).
   - 선택지가 1개뿐이면 투표 없이 즉시 결정(`resolveWithoutVote`)하며, 3개 항목이 모두 바로 결정되면 방이 곧바로 `PLANNING`으로 넘어갑니다.
3. **투표 및 만장일치 판정 (`AgendaService.vote` → `judge` → `AgendaItem.decidableOption`)**:
   - 투표 자격은 안건 생성 시각 이전에 합류한 멤버로 한정합니다(`!member.joinedAt.isAfter(agenda.createdAt)`).
   - `FINAL_PLAN`(최종 확정)에 반대 표가 1표라도 들어오면 반대 이유 코멘트와 함께 즉시 반대로 결정되고 방은 `PLANNING`으로 복귀합니다. 이때 `returnToPlanning`이 `REVIEWING` 체류 시간만큼 미처리 장소 후보의 응답 기한을 연장합니다.
   - 미결(`EXPIRED`) 시 재투표(`openNextRound`)는 자동으로 열리지 않고 멤버가 직접 다음 회차를 엽니다(기한 7일, 출발일 00:00 상한).
4. **출발일 00:00(D-DAY) 상한 & 최종 집계 (`capDeadline`, `runFinalTally`)**:
   - 모든 안건의 마감 시각은 출발일 00:00을 넘지 못합니다.
   - 출발일 00:00이 되면 `AgendaService.runFinalTally()`가 남아 있는 활동 멤버의 표만으로 최후 판정합니다(`FINAL_PLAN`은 반대 있으면 반대·없으면 동의, 설문 안건은 단독 최다 득표, 동점·무표는 미결 → 방 `EXPIRED`).

> [!IMPORTANT]
> **`@Transactional(propagation = Propagation.MANDATORY)`의 의미**
> `AgendaService.judge()`, `openSurveyAgendas()`, `memberLeft()`, `PlaceDeadlineService.extendDeadlinesForReviewing()` 등에 `MANDATORY`가 붙어 있습니다.
> 이는 반드시 호출자가 방 비관적 락(`roomService.getForUpdate`)을 잡은 트랜잭션 안에서만 호출하도록 강제하는 안전장치입니다.

---

### Chapter 4. 장소 검색 & 후보 칸반 보드 (`place`, `comment`, `infra/google`)

**읽어야 할 파일**
- [PlaceCandidate.java](../../backend/src/main/java/world/chakchak/domain/place/entity/PlaceCandidate.java)
- [PlaceCandidateService.java](../../backend/src/main/java/world/chakchak/domain/place/service/PlaceCandidateService.java)
- [PlaceDeadlineService.java](../../backend/src/main/java/world/chakchak/domain/place/service/PlaceDeadlineService.java)
- [GooglePlacesClient.java](../../backend/src/main/java/world/chakchak/infra/google/GooglePlacesClient.java)
- [CommentService.java](../../backend/src/main/java/world/chakchak/domain/comment/service/CommentService.java)

**핵심 설계 포인트**
1. **외부 API 호출을 트랜잭션 밖으로 빼는 3단계 패턴 (`PlaceCandidateService.register`)**:
   - `@Transactional` 대신 `TransactionTemplate`을 직접 씁니다.
   - **1단계(짧은 읽기 트랜잭션)**: 방 멤버, `PLANNING` 상태, 한도(여행 일수 × 10), 중복 여부를 먼저 검증해 유료 Google 호출이 낭비되지 않게 막습니다.
   - **2단계(트랜잭션 밖)**: `GooglePlacesClient.findById()` 호출(네트워크 대기 중 DB 커넥션·방 락 점유 방지).
   - **3단계(쓰기 트랜잭션)**: `roomService.getForUpdate(roomId)`로 방을 잠근 뒤 같은 검증을 다시 수행하고 저장합니다. 자유 방은 이 트랜잭션 안에서 즉시 `CONFIRMED`로 저장합니다.
2. **동적 응답 기한과 미응답 처리 뒤 과반수 확정**:
   - 조율 방 후보 등록 시 출발일 00:00까지 남은 시간의 1/3(최소 6시간, 최대 7일, 출발 시각 상한)을 `votingDeadlineAt`으로 저장합니다.
   - 기한이 지나면 `PlaceDeadlineScheduler` → `PlaceDeadlineService`가 미응답 활성 멤버에게 `ABSTAIN` 반응을 기록하고 `deadlineProcessedAt`을 남깁니다.
   - 처리 전에는 전원 `WANT`(만장일치)로만 확정할 수 있고, 처리 후에는 최소 `min(2, 활동 멤버 수)`명 이상이 응답(`WANT + NOPE`)하고 실제 응답자 초과 과반수(`want * 2 > responded`)가 동의하면 수동 확정할 수 있습니다.
3. **Google Places 비용 최적화 (`FieldMask`)**:
   - `Place Photos` API 호출을 두지 않고, Pro SKU 무료 범위 안에서 한글 분류명(`primaryTypeDisplayName`)과 Google 지도 링크(`googleMapsUri`)를 받아 제공합니다.
4. **코멘트와 후보 삭제 간 경합 차단**:
   - 코멘트 작성(`addComment`)은 방 잠금을 잡지 않습니다. 대신 후보 삭제 시 `findByIdForUpdate`로 후보 행을 잠그고, 코멘트 쪽에서는 삭제와 겹쳐 FK 예외(`DataIntegrityViolationException`)가 나면 500 대신 `PLACE_CANDIDATE_NOT_FOUND`로 변환합니다.

---

### Chapter 5. 일차별 일정 보드와 메모 보드 (`schedule`, `memo`)

**읽어야 할 파일**
- [ScheduleController.java](../../backend/src/main/java/world/chakchak/domain/schedule/controller/ScheduleController.java)
- [ScheduleBoardService.java](../../backend/src/main/java/world/chakchak/domain/schedule/service/ScheduleBoardService.java)
- [MemoBoardService.java](../../backend/src/main/java/world/chakchak/domain/memo/service/MemoBoardService.java)

**핵심 설계 포인트**
1. **이중 동시성 방어 (비관적 락 + 수동 버전 체크)**:
   - 쓰기 요청마다 `roomService.getForUpdate(roomId)`로 방을 잠가 순서 계산 충돌을 차단합니다.
   - 동시에 클라이언트가 보낸 `dayVersion`과 DB의 `ScheduleDay.version`을 비교해 다르면 `SCHEDULE_VERSION_CONFLICT`와 최신 버전 번호를 돌려줍니다. 실제로 바뀐 값이 없으면 버전을 올리지 않아 불필요한 충돌을 줄입니다.
2. **Gap 기반 `sortOrder` & 2-Phase Renumbering (`sortOrderAt`, `renumber`)**:
   - 블록 추가·이동 시 전체 행을 갱신하지 않도록 `1000` 간격으로 순서값을 두고, 사이에 끼워 넣을 때는 중간값을 넣습니다.
   - 간격이 바닥나면 `(schedule_day_id, sort_order)` UNIQUE 제약을 피하기 위해 ① 모든 블록을 음수(`-1, -2...`)로 바꿔 `flush()` → ② 다시 `1000, 2000...`으로 바꿔 `flush()`하는 2단계 재번호 매기기를 수행합니다.
3. **자유 방 메모 보드 (`MemoBoardService`)**:
   - 조율 방에서는 409(`ROOM_TYPE_NOT_SUPPORTED`)로 차단하고, 자유 방에서는 방 잠금(`getForUpdate`) 안에서 카테고리(최대 10개)·메모(카테고리당 최대 50개)와 `1000` 간격 순서값을 안전하게 관리합니다. 메모 수정 시에는 `memo_item.version` 낙관적 락으로 동시 덮어쓰기를 `409 MEMO_VERSION_CONFLICT`로 차단하며, 변경 내용이 동일하면 불필요한 활동 내역과 SSE를 발행하지 않습니다.

---

### Chapter 6. 변경 기록 & 실시간 SSE 전파 (`changelog`)

**읽어야 할 파일**
- [ChangeLogService.java](../../backend/src/main/java/world/chakchak/domain/changelog/service/ChangeLogService.java)
- [ChangeLogStreamListener.java](../../backend/src/main/java/world/chakchak/domain/changelog/service/ChangeLogStreamListener.java)
- [ChangeLogStreamService.java](../../backend/src/main/java/world/chakchak/domain/changelog/service/ChangeLogStreamService.java)
- [ChangeLogReplayService.java](../../backend/src/main/java/world/chakchak/domain/changelog/service/ChangeLogReplayService.java)

**핵심 개념: SSE 이벤트 2종류**

| 구분 | 이벤트명 | DB 저장 (`change_log`) | SSE `id` | 재연결 시 Replay | 예시 |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **영속 이벤트** | `activity` | O | 로그 ID | O (최대 200건) | 멤버 합류/퇴장, 설문 마감, 안건 열림/결정, 장소 등록/단계변경/기한마감/확정/삭제, 일정·메모 변경 |
| **일시 이벤트** | `vote.updated`, `place.agreement_changed`, `comment.created`, `member.left`, `room.status_changed` | X | 없음(`null`) | X | 실시간 득표 수·반응 수 갱신, 코멘트, 방 만료 |

**실시간 전파 & 재연결 누락 방지 흐름**

```mermaid
sequenceDiagram
    participant Svc as "도메인 Service"
    participant DB as "MySQL (change_log)"
    participant Listener as "ChangeLogStreamListener"
    participant Stream as "ChangeLogStreamService"
    participant Client as "같은 방 멤버들 (SSE)"

    Svc->>DB: "비즈니스 변경 + ChangeLog 저장"
    Svc->>Listener: "publishEvent(RoomEvent)"
    Note over Svc,DB: "트랜잭션 COMMIT 완료"
    Listener->>Stream: "publishAfterCommit (AFTER_COMMIT)"
    alt "연결 초기화 완료 (initialized == true)"
        Stream->>Client: "SseEmitter.send(event)"
    else "연결 초기화 중 (initialized == false)"
        Stream->>Stream: "TreeMap pending 버퍼에 임시 적재"
        Note over Stream: "Replay 완료 후 lastSentActivityId 초과분만 flush"
    end
```

**`ChangeLogStreamService` 핵심 디테일 4가지**
1. **왜 `AFTER_COMMIT`인가?** 트랜잭션이 롤백됐을 때 클라이언트에 잘못된 데이터가 전파되거나, 클라이언트가 즉시 재조회했을 때 아직 커밋 전 데이터를 읽는 문제를 막습니다.
2. **연결 직후 레이스 컨디션 해결 (`pending` TreeMap)**: 연결 객체를 `connections` 맵에 먼저 등록해 두고, DB Replay가 끝나기 전에 도착한 이벤트는 `pending`에 모아 두었다가 `lastSentActivityId`보다 큰 ID만 순서대로 보냅니다.
3. **과도한 밀림 방지 (`resync.required`)**: `Last-Event-ID` 이후 놓친 로그가 200건을 넘으면([ChangeLogReplayService.java](../../backend/src/main/java/world/chakchak/domain/changelog/service/ChangeLogReplayService.java)) 개별 재생 대신 `resync.required` 이벤트를 내려 프론트가 전체 화면을 다시 조회하게 합니다.
4. **연결 관리**: 멤버당 최대 3개 연결(초과 시 가장 오래된 연결 종료), 타임아웃 30분, 25초마다 keep-alive ping 전송.

---

### Chapter 7. 시간 제어(`Clock`)와 기한 스케줄러

**읽어야 할 파일**
- [ClockConfig.java](../../backend/src/main/java/world/chakchak/global/config/ClockConfig.java)
- [AgendaDeadlineScheduler.java](../../backend/src/main/java/world/chakchak/domain/agenda/service/AgendaDeadlineScheduler.java)
- [PlaceDeadlineScheduler.java](../../backend/src/main/java/world/chakchak/domain/place/scheduler/PlaceDeadlineScheduler.java)
- [RoomCleanupScheduler.java](../../backend/src/main/java/world/chakchak/domain/room/service/RoomCleanupScheduler.java)

**핵심 설계 포인트**
1. **매분 실행되는 기한 스케줄러**:
   - `AgendaDeadlineScheduler`: 설문 마감 → 안건 마감 → 출발일 00:00 최종 집계 순서로 처리합니다.
   - `PlaceDeadlineScheduler`: 응답 기한이 지난 미확정 장소 후보를 찾아 미응답 활성 멤버에게 `ABSTAIN`을 기록합니다.
   - **방별 독립 트랜잭션**: 대상 방 ID 목록을 먼저 조회한 뒤 반복문 안에서 방마다 별도 트랜잭션과 `try-catch`로 처리해, 한 방의 오류가 다른 방의 마감 작업을 멈추지 않게 합니다.
2. **시간대 및 `Clock` 주입**:
   - 코드 어디에도 인자 없는 `LocalDateTime.now()`를 쓰지 않고 `LocalDateTime.now(clock)`을 사용합니다. 덕분에 테스트에서 기한 경과와 출발일 00:00을 자유롭게 제어할 수 있습니다.
   - 방 잠금(`getForUpdate`)이 필요한 곳은 **잠금을 획득한 직후**에 `LocalDateTime.now(clock)`을 호출해, 락을 기다리는 사이 마감 시각이 지나 버리는 경계 오류를 막습니다.

---

## 4. 자가점검 Q&A (10문항)

질문을 먼저 보고 답을 떠올린 뒤 펼쳐서 확인해 보세요.

<details>
<summary><b>Q1. 왜 방 관련 쓰기 작업마다 <code>roomService.getForUpdate(roomId)</code>로 비관적 락을 거나요?</b></summary>

같은 여행방 안에서 동시에 일어나는 쓰기(마지막 두 멤버의 동시 투표, 투표와 퇴장의 동시 발생, 두 사람의 동시 일정 이동, 마지막 설문 제출과 마감 스케줄러의 충돌)를 **방 단위로 직렬화**하기 위해서입니다. 다른 방끼리는 서로 다른 행을 잠그므로 영향을 주지 않고, 같은 방 안에서는 판정이 중복 실행되거나 상태가 어긋나는 동시성 버그를 확실하게 차단합니다.
</details>

<details>
<summary><b>Q2. <code>PlaceCandidateService.register()</code>에는 왜 <code>@Transactional</code>을 안 붙이고 <code>TransactionTemplate</code>을 썼나요?</b></summary>

메서드 전체에 `@Transactional`을 걸면 Google Places API HTTP 응답을 기다리는 동안 DB 커넥션과 방 락을 붙잡고 있게 됩니다. 그래서 `읽기 트랜잭션(권한·상태·한도·중복 선검증)` → `트랜잭션 밖(Google API 호출)` → `쓰기 트랜잭션(방 락 + 재검증 + 저장)`으로 트랜잭션 범위를 최소화했습니다.
</details>

<details>
<summary><b>Q3. <code>AgendaService.vote()</code>에서 <code>LocalDateTime.now(clock)</code>을 왜 <code>getForUpdate()</code> 다음 줄에서 부르나요?</b></summary>

락을 기다리는 동안 마감 시각이 지났을 수 있기 때문입니다. 락 획득 전에 시각을 구해 두면 이미 마감된 안건에 투표가 통과되는 버그가 생길 수 있습니다.
</details>

<details>
<summary><b>Q4. <code>ScheduleBoardService.renumber()</code>에서 순서를 다시 매길 때 왜 음수(<code>-1, -2...</code>)로 바꿨다가 <code>flush()</code>하고 다시 양수로 바꾸나요?</b></summary>

`schedule_item` 테이블에 `(schedule_day_id, sort_order)` UNIQUE 제약이 걸려 있기 때문입니다. 기존에 `1000, 2000`이 있는 상태에서 바로 새 값으로 덮어쓰면 SQL 실행 순서에 따라 중간에 중복 키 위반이 발생할 수 있습니다. 아무도 쓰지 않는 음수로 먼저 피신시켜 `flush`한 뒤 `1000, 2000...`으로 안전하게 재배치합니다.
</details>

<details>
<summary><b>Q5. 일정 보드에 이미 방 비관적 락(<code>getForUpdate</code>)이 있는데 왜 <code>dayVersion</code> 체크까지 따로 하나요?</b></summary>

비관적 락은 서버에 동시에 도착한 두 요청의 실행만 줄 세울 뿐, 한 사용자가 10초 전 화면(v1)을 보고 수정했는데 그사이 다른 사용자가 이미 저장(v2)해 둔 상황은 막지 못합니다. `dayVersion` 체크로 낡은 화면 기준의 덮어쓰기(Lost Update)를 막고 최신 보드를 다시 불러오게 합니다.
</details>

<details>
<summary><b>Q6. SSE 이벤트를 왜 <code>@TransactionalEventListener(phase = AFTER_COMMIT)</code>로 보내나요?</b></summary>

트랜잭션 도중에 SSE를 보내면 ① 나중에 예외로 롤백됐을 때 클라이언트에 잘못된 데이터가 전파되고, ② 클라이언트가 이벤트를 받고 즉시 재조회 API를 호출했을 때 아직 커밋 전이라 이전 데이터를 읽게 됩니다. `AFTER_COMMIT`으로 DB 반영이 확정된 뒤에만 전파합니다.
</details>

<details>
<summary><b>Q7. SSE 연결 직후 <code>ChangeLogReplayService</code>로 놓친 이력을 조회하는 사이에 새 이벤트가 발생하면 유실되지 않나요?</b></summary>

유실되지 않습니다. `ChangeLogStreamService.connect()`에서 DB 조회 전에 `StreamConnection`을 먼저 `connections` 맵에 등록합니다. 초기화 완료(`initialized = true`) 전 도착한 이벤트는 `TreeMap pending`에 쌓아 두고, Replay 전송이 끝난 뒤 `lastSentActivityId`보다 큰 ID의 이벤트만 순서대로 꺼내 보냅니다.
</details>

<details>
<summary><b>Q8. <code>RoomLeaveService.leave()</code>에서 <code>RoomMemberLeftEvent</code>를 왜 <code>recordMemberLeft</code>보다 먼저 발행하나요?</b></summary>

커밋 후 리스너는 이벤트가 발행된 순서대로 실행됩니다. 나간 멤버의 SSE 연결을 닫는 이벤트를 먼저 발행해야, 같은 트랜잭션에서 뒤이어 생성되는 퇴장 기록·안건 재판정·설문 마감 이벤트가 방금 나간 멤버에게 전송되지 않습니다.
</details>

<details>
<summary><b>Q9. <code>room</code>과 <code>agenda</code> 사이의 순환 의존을 어떻게 피했나요?</b></summary>

`agenda`가 `room`을 참조하는 상황에서 `RoomSummaryService`가 미투표 안건 목록을 알아야 했습니다. `room` 패키지에 `UnvotedAgendaProvider` 인터페이스를 정의하고, `agenda` 패키지의 `UnvotedAgendaFinder`가 이를 구현하게 하여 의존성 역전(DIP)으로 순환 참조를 끊었습니다.
</details>

<details>
<summary><b>Q10. <code>open-in-view: false</code>를 켠 상태에서 <code>LazyInitializationException</code>을 어떻게 피하고 있나요?</b></summary>

모든 조회 서비스에 `@Transactional(readOnly = true)`를 붙여 트랜잭션 안에서 필요한 연관 엔티티를 DTO record로 변환 완료한 뒤 반환합니다. 또한 목록 조회에서는 `@EntityGraph`, `default_batch_fetch_size: 100`, `IN` 절 일괄 조회를 활용해 N+1 쿼리도 함께 방지했습니다.
</details>

---

## 5. 코드를 직접 따라가 보는 5가지 추적 실습

1. **설문 → 안건 → 계획 전환**: [SurveyController.java](../../backend/src/main/java/world/chakchak/domain/survey/controller/SurveyController.java)의 설문 제출 메서드에서 출발해 `Room.startPlanning()`까지 도달해 보기
2. **최종 확정과 복귀 시 기한 연장**: [FinalReviewController.java](../../backend/src/main/java/world/chakchak/domain/agenda/controller/FinalReviewController.java)에서 출발해 만장일치 확정 경로와 반대 복귀(`returnToPlanning` → `extendDeadlinesForReviewing`) 경로 비교하기
3. **SSE 한 바퀴 돌기**: [ScheduleBoardService.java](../../backend/src/main/java/world/chakchak/domain/schedule/service/ScheduleBoardService.java)의 `changeLogService` 기록 호출이 `SseEmitter.send()`에 닿기까지 거치는 클래스 4개 추적하기
4. **테스트를 스펙으로 읽기**: `backend/src/test/java/world/chakchak/domain/agenda/`와 `place/` 안의 테스트 메서드 이름을 훑으며 경계 조건 파악하기
5. **Swagger로 직접 호출하기**: `backend/`에서 로컬 DB(`docker compose up -d`)와 서버(`./gradlew bootRun --args='--spring.profiles.active=local'`)를 띄우고 `/swagger-ui.html`에서 회원가입 → 로그인 → 방 생성 → 설문 제출까지 직접 실행해 보기
