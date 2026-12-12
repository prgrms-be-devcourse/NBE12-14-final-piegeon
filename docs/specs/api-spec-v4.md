# 여행 계획 서비스 API 명세서 v4

지금 코드(dev, #208 머지 시점, 2026-12-06) 기준의 API 명세예요. 코드와 다른 점이 있으면 코드가 맞고, 이 문서를 고쳐요. 버전마다 바뀐 점은 [api-changelog.md](api-changelog.md)에 따로 모아 뒀어요.

## 0-1. 방 종류

방을 만들 때(R-01 `type`) 정하고, 만든 뒤에는 바꾸지 않아요. `type`을 보내지 않으면 조율 방이에요.

| | 조율 방 (`COORDINATED`) | 자유 방 (`FREE`) |
| --- | --- | --- |
| 진행 | 설문 → 안건 투표 → 장소·일정 → 최종 확정 투표 | 장소와 일정을 바로 짜요 |
| 처음 상태 | `SURVEYING` | `PLANNING` (계속 그대로) |
| 의견 마감 | 생성 + 3일, 최대 `D-DAY` | 없음 (`null`) |
| 장소 | 투표 기한 전에는 전원 동의, 기한이 지나면 응답자 과반으로 확정 (P-06) | **올리는 순간 확정** |
| 쓸 수 있는 기능 | 설문(S-02~S-05), 안건(V-*), 최종 확정(C-01) | 메모 보드(M-01~M-07) |
| 합류할 때 설문 | 최종 확정 전이면 요구 | 요구하지 않음 |

다른 방 종류의 기능을 부르면 `409 ROOM_TYPE_NOT_SUPPORTED`예요. 아래 "기한과 진행 규칙"은 조율 방 이야기예요.

## 기한과 진행 규칙

**기준 시각**: 모든 기한은 **출발일 00:00(한국 시간)**을 넘지 않아요. 이하 `D-DAY`라고 써요.

| 무엇 | 기한 | `D-DAY`가 되면 |
| --- | --- | --- |
| 설문 (의견 마감) | 방 생성 + 3일, `D-DAY`보다 늦으면 `D-DAY` | 마감 전이면 방 `EXPIRED` |
| 설문 안건 1회차 | 설문 마감 + 4일, `D-DAY`보다 늦으면 `D-DAY` | 최종 집계 |
| 설문 안건 다음 회차 (V-04) | 연 시점 + 7일, 최대 `D-DAY` | 최종 집계 |
| 최종 확정 투표 (C-01) | 연 시점 + 7일, 최대 `D-DAY` | 최종 집계 |
| 자유 안건 (V-09) | 연 시점 + 7일, 최대 `D-DAY` | 집계 없음. 기한이 지나면 미결 |
| 장소 후보 투표 (P-02) | 등록 시점부터 출발까지 남은 시간의 1/3, 6시간~7일로 맞추고 최대 `D-DAY` (7-1) | - |
| 방 전체 (최종 확정) | `D-DAY` | `FINALIZED`가 아니면 방 `EXPIRED` |

`D-DAY`가 지나면 안건을 새로 열 수 없어요 (`409 AGENDA_DEADLINE_PASSED`).

**1. 설문 (방 SURVEYING)**

- 남은 멤버 **전원이 내면** 바로 마감돼요. 혼자인 방은 내는 즉시 마감돼요.
- 의견 마감(생성 + 3일)이 지났고 제출이 1건 이상이면 마감돼요. 0건이면 방이 `EXPIRED`가 돼요.
- 마감되면 예산·숙소 타입·이동 강도 안건 1회차가 열려요. 답이 하나뿐인 항목(모두 같은 답)은 투표 없이 바로 결정돼요. 세 항목이 모두 그렇게 정해지면 방이 바로 PLANNING이 돼요.

**2. 설문 안건 투표 (SURVEYING 안에서)**

- 자격자(안건이 열린 시각까지 들어온 멤버) 전원이 같은 선지를 고르면 그 순간 결정돼요.
- 미투표자가 있어도 **자격자 과반이 투표했고 낸 표가 모두 같으면**, 멤버가 V-10으로 그 선지로 확정하거나 V-04로 다음 회차를 열 수 있어요. 표가 갈렸으면 지금처럼 다음 회차로 가요.
- 기한까지 결정되지 않으면 미결(`EXPIRED`)이 돼요. 다음 회차는 **멤버가 V-04로 직접** 열어요. 기한 전에도 V-04로 지금 회차를 닫고 다음 회차를 열 수 있어요.
- 세 항목이 모두 결정되면 방이 PLANNING으로 넘어가요.

**3. 최종 확정 투표 (PLANNING → REVIEWING)**

- 멤버가 C-01로 열어요. 연 사람은 동의한 것으로 들어가요. 그래서 혼자인 방은 열자마자 FINALIZED가 돼요.
- 반대가 한 표라도 들어오면 그 자리에서 끝나고 방이 PLANNING으로 돌아가요. 반대할 때는 이유(코멘트)가 필수예요.
- 기한까지 전원이 동의하지 않으면 미결이 되고 방이 PLANNING으로 돌아가요. 고친 뒤 C-01로 다시 열면 다음 회차예요.
- 최종 투표를 열면 투표 중인 자유 안건은 미결로 끝나요.

**4. `D-DAY` 최종 집계 (스케줄러)**

출발일 00:00이 되면 아직 결정되지 않은 안건을 **남아 있는 멤버가 낸 표만으로** 정해요.

| 방 상태 | 처리 | 결과 |
| --- | --- | --- |
| SURVEYING, 설문 마감 전 | 집계하지 않음 | 방 `EXPIRED` |
| SURVEYING, 안건 단계 | 항목마다 가장 최근 회차를 집계. **단독 1위**면 결정. 미결로 끝난 뒤 다음 회차를 안 연 항목도 그 회차 표로 집계 | 하나라도 동점이거나 표가 없으면 방 `EXPIRED`. 세 항목이 모두 결정돼도 최종 확정 전이라 방 `EXPIRED` |
| REVIEWING | 반대가 있으면 반대, 반대 없이 표가 있으면 동의 | 동의면 FINALIZED. 반대이거나 표가 없으면 방 `EXPIRED` |
| PLANNING (조율 방) | 집계 없음 | 방 `EXPIRED` |
| 자유 방 | 대상 아님 | PLANNING 그대로 |

`D-DAY`부터는 최종 확정 투표를 열 수 없어서(`AGENDA_DEADLINE_PASSED`), 집계가 끝났는데도 `FINALIZED`가 아닌 조율 방은 모두 `EXPIRED`로 닫아요. 이때 투표 중인 자유 안건은 미결로 끝나고, 방 만료는 변경 이력 없이 SSE `room.status_changed`로만 알려요.

**5. 방 만료(`EXPIRED`)와 삭제**

- 만료 조건: 의견 마감에 제출 0건, `D-DAY`에 설문 마감 전, `D-DAY` 집계 뒤에도 조율 방이 `FINALIZED`가 아님
- `EXPIRED` 방은 읽기 전용이고 합류할 수 없어요 (`410 ROOM_EXPIRED`)
- 삭제는 상태와 무관하게 매일 03:00에 해요 (11-1)

---

## 1. 공통 규약

모든 API는 `/api`로 시작하고 JSON을 주고받아요. 여행방 안의 데이터는 `/api/rooms/{roomId}/...` 경로로만 접근해요.

### 1-1. 세션 인증

| 항목 | 규칙 |
| --- | --- |
| 세션 | Spring Session JDBC (`SPRING_SESSION` 테이블). 로그인 성공 시 세션 ID를 새로 발급 (세션 고정 공격 방어) |
| 쿠키 | `HttpOnly`, `SameSite=Lax`, 운영에서는 `Secure` |
| 세션 만료 | 마지막 요청 후 14일 |
| 세션에 넣는 값 | `userId`, `email`만. 이름처럼 바뀌는 값은 필요할 때 DB에서 읽음 |
| CSRF | 끔. `SameSite=Lax` 쿠키와 CORS 허용 주소 제한으로 막음 |
| CORS | 허용 출처를 정확히 지정, `allowCredentials = true`. 프론트는 `credentials: 'include'` |
| 요청한 사람 | 세션에서만 꺼냄. 본문에 `userId`, `memberId`를 받지 않음 |
| 로그인 없이 열린 경로 | 가입, 로그인, 로그아웃, 초대 미리보기, `/actuator/health`, `/actuator/prometheus`, Swagger |

**멤버 검사** (`/api/rooms/{roomId}/**` 전부)

1. 방이 없으면 `404 ROOM_NOT_FOUND`
2. 이 방의 멤버가 아니거나 나간 멤버면 `403 FORBIDDEN` (나간 방은 읽기도 불가)

### 1-2. 형식 규칙

| 항목 | 규칙 |
| --- | --- |
| ID | 숫자(Long) |
| 시각 | 한국 시간 ISO-8601, 오프셋 없음 (`2026-11-12T21:30:00`). 서버는 `LocalDateTime.now(clock)`(Asia/Seoul)로만 현재 시각을 구하고, DB에도 한국 시각을 그대로 저장 |
| 날짜 / 블록 시각 | `yyyy-MM-dd` / `HH:mm` |
| 금액 | 원 단위. 예산은 **만원 단위로 반올림**해서 비교·저장 (1,226,000원 → 123만원) |
| enum | 대문자 코드. 화면 글자가 필요한 곳은 `{"value":"HOTEL","label":"전문 숙박시설(호텔·리조트)"}` |
| 빈 값 | 응답 객체의 필드는 `null`로 내려줌. 단 공통 응답의 `message`, `data`는 값이 없으면 빠짐 |
| 페이지 | 변경 이력만 커서 방식. 나머지는 방 하나 범위라 전체 반환 |

"후발 참여자"는 방이 PLANNING이 된 뒤에 설문을 낸 멤버를 뜻해요.

### 1-3. 공통 응답

```json
// 성공 (code + message + data)
{ "success": true, "code": "ROOM_CREATED", "message": "여행방을 만들었습니다.", "data": { } }

// 성공, 보낼 메시지가 없을 때 (code + data)
{ "success": true, "code": "ROOM_FETCHED", "data": { } }

// 성공, 보낼 데이터가 없을 때 (code + message)
{ "success": true, "code": "ROOM_LEFT", "message": "방에서 나갔습니다." }

// 에러 (code + message, 필요하면 data)
{
  "success": false,
  "code": "SCHEDULE_VERSION_CONFLICT",
  "message": "다른 멤버가 먼저 일정을 고쳤어요. 최신 일정을 다시 불러와 주세요.",
  "data": { "dayId": 3, "currentVersion": 8 }
}
```

- `code`는 에러 enum 상수 이름이 그대로 나가요. 에러 enum은 도메인별 `errorcode` 패키지에 있어요.
- 요청 본문 검증이 실패하면 `400 INVALID_INPUT`이고, 어느 필드가 왜 틀렸는지 `data`에 담아요.
- 다른 방의 대상을 가리키는 id는 403이 아니라 404로 돌려줘요.

| HTTP | 쓰는 경우 |
| --- | --- |
| 400 | 입력 형식·값 오류 |
| 401 | 로그인 안 됨, 세션 만료, 로그인 실패 |
| 403 | 권한 없음 (멤버 아님, 나간 멤버, 투표 자격 없음, 남의 선지) |
| 404 | 대상 없음 (다른 방 대상 포함) |
| 409 | 단계, 마감, 버전 충돌, 중복, 개수 초과 |
| 410 | 만료된 방에 합류 |
| 429 | 호출 횟수 초과 (`Retry-After` 헤더) |
| 502 | Google Places 오류 |

**공통 에러 코드** (`CommonErrorCode`)

| code | HTTP | message |
| --- | --- | --- |
| INVALID_INPUT | 400 | 입력한 내용을 다시 확인해 주세요. |
| UNAUTHORIZED | 401 | 로그인이 필요해요. |
| FORBIDDEN | 403 | 볼 수 있는 권한이 없어요. |
| NOT_FOUND | 404 | 요청한 주소를 찾을 수 없어요. |
| METHOD_NOT_ALLOWED | 405 | 지원하지 않는 요청 방식이에요. |
| UNSUPPORTED_MEDIA_TYPE | 415 | 지원하지 않는 요청 형식이에요. |
| INVALID_STATUS | 409 | 지금 단계에서는 할 수 없어요. |
| VERSION_CONFLICT | 409 | 다른 사람이 먼저 고쳤어요. 최신 내용을 다시 불러와 주세요. |
| TOO_MANY_REQUESTS | 429 | 요청이 너무 많아요. 잠시 후 다시 시도해 주세요. |
| TOO_MANY_STREAMS | 429 | 동시에 열어 둔 화면이 너무 많아요. 다른 탭을 닫아 주세요. |
| INTERNAL_ERROR | 500 | 서버에 문제가 생겼어요. 잠시 후 다시 시도해 주세요. |
| EXTERNAL_API_ERROR | 502 | 다른 서비스에서 정보를 받아 오지 못했어요. 잠시 후 다시 시도해 주세요. |

도메인별 에러 코드의 `message`도 같은 해요체예요. 정확한 문구는 각 도메인의 `errorcode` enum을 보면 돼요.

### 1-4. 동시성 원칙

1. **상태를 바꾸는 쓰기는 트랜잭션의 첫 쿼리로 `plan_room` 행을 잠가요** (`SELECT ... FOR UPDATE`). 같은 방의 쓰기가 한 줄로 서서, "마지막 한 명" 판정(설문 마감, 만장일치, 전원 동의)이 한 번만 일어나요. 예외는 조회, 코멘트 작성, 확인 시각 갱신, 회원·방 생성이에요.
2. **현재 시각은 잠금을 잡은 뒤에 구해요.** 잠금을 기다리는 사이 마감이 지났을 수 있어서예요.
3. **낡은 화면은 버전으로 감지해요.** 일정 보드 쓰기는 클라이언트가 본 `dayVersion`을 보내고, 다르면 409예요.
4. **DB 유니크 제약은 마지막 방어선이에요.** 서비스에서 먼저 검사하고, 제약 위반이 나면 알맞은 409로 바꿔요.
5. **상태 변경, 파생 상태, 변경 이력은 같은 트랜잭션**이에요. SSE 전송만 커밋 후에 해요.
6. **Google Places는 트랜잭션 밖에서** 불러요. 잠금을 잡은 채 느린 네트워크를 기다리지 않으려고요.

### 1-5. 호출 제한

운영 프로필에서만 켜져요. 로그인 전 API는 IP로, 로그인 후 API는 사용자로 세요. 서버 메모리(Caffeine)에 두므로 서버가 늘면 공유 저장소로 바꿔야 해요.

| API | 기준 | 한도 |
| --- | --- | --- |
| A-01 회원가입 | IP | 시간당 50회 |
| A-02 로그인 | IP | 분당 60회 |
| R-04 초대 미리보기 | IP | 분당 20회 |
| R-01 여행방 생성 | 사용자 | 시간당 10회 |
| P-01 장소 검색 | 사용자 | 분당 30회 |
| P-02 장소 후보 등록 | 사용자 | 분당 30회 |

프록시 뒤에서도 실제 접속 IP로 세도록 `server.forward-headers-strategy: native`를 켜 뒀어요.

---

## 2. API 목록

REST API 54개와 SSE 스트림 1개예요. 경로의 `…`는 `/api/rooms`를 줄인 거예요.

| ID | Method | 경로 | 설명 | 성공 code |
| --- | --- | --- | --- | --- |
| A-01 | POST | `/api/auth/signup` | 회원가입 | USER_CREATED |
| A-02 | POST | `/api/auth/login` | 로그인, 세션 쿠키 발급 | LOGIN_SUCCESS |
| A-03 | POST | `/api/auth/logout` | 로그아웃 (204) | 없음 |
| A-04 | GET | `/api/users/me` | 내 정보 | USER_FETCHED |
| R-01 | POST | `…` | 여행방 생성 | ROOM_CREATED |
| R-02 | GET | `…` | 내 방 목록 | ROOMS_FETCHED |
| R-03 | GET | `…/{roomId}` | 방 상세 | ROOM_FETCHED |
| R-04 | GET | `…/invites/{inviteCode}` | 초대 미리보기 (비로그인 허용) | INVITE_PREVIEW_FETCHED |
| R-05 | POST | `…/invites/{inviteCode}/join` | 초대 코드로 합류 | ROOM_JOINED |
| R-06 | DELETE | `…/{roomId}/members/me` | 나가기 (재합류 불가) | ROOM_LEFT |
| S-01 | GET | `/api/survey-options` | 설문 선택지와 제한값 | SURVEY_OPTIONS_FETCHED |
| S-02 | POST | `…/{roomId}/survey` | 설문 제출 | SURVEY_SUBMITTED |
| S-03 | GET | `…/{roomId}/survey/me` | 내 설문 | SURVEY_FETCHED |
| S-04 | GET | `…/{roomId}/surveys/status` | 멤버별 제출 여부 | SURVEY_STATUS_FETCHED |
| S-05 | GET | `…/{roomId}/survey/report` | 조율 리포트 (마감 후) | SURVEY_REPORT_FETCHED |
| S-06 | GET | `…/{roomId}/survey/members/{memberId}` | 다른 멤버의 설문 (마감 후) | SURVEY_FETCHED |
| V-01 | GET | `…/{roomId}/agendas` | 안건 목록 | AGENDAS_FETCHED |
| V-02 | GET | `…/{roomId}/agendas/{agendaId}` | 안건 상세, 선지별 투표자 | AGENDA_FETCHED |
| V-03 | PUT | `…/{roomId}/agendas/{agendaId}/vote` | 투표·표 바꾸기 | VOTE_SAVED |
| V-11 | DELETE | `…/{roomId}/agendas/{agendaId}/vote` | 내 표 취소 | VOTE_DELETED |
| V-04 | POST | `…/{roomId}/agendas/{agendaId}/next-round` | 미결·투표 중 안건의 다음 회차 | AGENDA_ROUND_OPENED |
| V-05 | GET | `…/{roomId}/agendas/{agendaId}/comments` | 안건 코멘트 목록 | COMMENTS_FETCHED |
| V-06 | POST | `…/{roomId}/agendas/{agendaId}/comments` | 안건 코멘트 작성 | COMMENT_CREATED |
| V-07 | POST | `…/{roomId}/agendas/{agendaId}/options` | 예산 선지 추가 | OPTION_CREATED |
| V-08 | DELETE | `…/{roomId}/agendas/{agendaId}/options/{optionId}` | 예산 선지 삭제 | OPTION_DELETED |
| V-09 | POST | `…/{roomId}/agendas` | 자유 안건 열기 | AGENDA_CREATED |
| V-10 | POST | `…/{roomId}/agendas/{agendaId}/accept` | 미투표자를 뺀 만장일치로 확정 | AGENDA_ACCEPTED |
| C-01 | POST | `…/{roomId}/final-review` | 최종 확정 투표 열기 | FINAL_REVIEW_OPENED |
| P-01 | GET | `…/{roomId}/places/search?query=&pageToken=` | Google 장소 검색 | PLACES_SEARCHED |
| P-02 | POST | `…/{roomId}/place-candidates` | 장소 후보 등록 | PLACE_CANDIDATE_CREATED |
| P-03 | GET | `…/{roomId}/place-candidates` | 칸반 보드 | PLACE_CANDIDATES_FETCHED |
| P-04 | PUT | `…/{roomId}/place-candidates/{placeId}/reaction` | 내 반응 정하기 | PLACE_REACTION_SAVED |
| P-05 | DELETE | `…/{roomId}/place-candidates/{placeId}/reaction` | 내 반응 지우기 | PLACE_REACTION_DELETED |
| P-06 | POST | `…/{roomId}/place-candidates/{placeId}/confirm` | 확정하기 | PLACE_CONFIRMED |
| P-07 | DELETE | `…/{roomId}/place-candidates/{placeId}` | 후보 삭제 | PLACE_CANDIDATE_DELETED |
| P-08 | GET | `…/{roomId}/place-candidates/{placeId}/comments` | 장소 코멘트 목록 | COMMENTS_FETCHED |
| P-09 | POST | `…/{roomId}/place-candidates/{placeId}/comments` | 장소 코멘트 작성 | COMMENT_CREATED |
| P-10 | GET | `…/{roomId}/place-candidates/{placeId}` | 장소 상세 (사이드바) | PLACE_CANDIDATE_FETCHED |
| M-01 | GET | `…/{roomId}/memo-board` | 메모 보드 (자유 방) | MEMO_BOARD_FETCHED |
| M-02 | POST | `…/{roomId}/memo-categories` | 메모 카테고리 추가 | MEMO_CATEGORY_CREATED |
| M-03 | PATCH | `…/{roomId}/memo-categories/{categoryId}` | 메모 카테고리 이름 수정 | MEMO_CATEGORY_UPDATED |
| M-04 | DELETE | `…/{roomId}/memo-categories/{categoryId}` | 메모 카테고리 삭제 (안의 메모도) | MEMO_CATEGORY_DELETED |
| M-05 | POST | `…/{roomId}/memo-categories/{categoryId}/memos` | 메모 추가 | MEMO_CREATED |
| M-06 | PATCH | `…/{roomId}/memos/{memoId}` | 메모 내용 수정 | MEMO_UPDATED |
| M-07 | DELETE | `…/{roomId}/memos/{memoId}` | 메모 삭제 | MEMO_DELETED |
| B-01 | GET | `…/{roomId}/schedule` | 보드 전체 | SCHEDULE_FETCHED |
| B-02 | POST | `…/{roomId}/schedule-days/{dayId}/items` | 블록 추가 | SCHEDULE_ITEM_CREATED |
| B-03 | PATCH | `…/{roomId}/schedule-items/{itemId}/position` | 블록 이동 (다른 날 포함) | SCHEDULE_ITEM_MOVED |
| B-04 | PATCH | `…/{roomId}/schedule-items/{itemId}` | 블록 시간·메모 수정 | SCHEDULE_ITEM_UPDATED |
| B-05 | DELETE | `…/{roomId}/schedule-items/{itemId}?dayVersion=` | 블록 삭제 | SCHEDULE_ITEM_DELETED |
| B-06 | PATCH | `…/{roomId}/schedule-days/{dayId}/position` | 두 날 맞바꾸기 | SCHEDULE_DAYS_SWAPPED |
| E-01 | GET (SSE) | `…/{roomId}/events` | 실시간 이벤트 구독 | - |
| H-01 | GET | `…/{roomId}/change-logs?cursor=&size=` | 변경 이력 (커서) | CHANGE_LOGS_FETCHED |
| H-02 | GET | `…/{roomId}/summary` | 비접속 요약 | ROOM_SUMMARY_FETCHED |
| H-03 | POST | `…/{roomId}/seen` | 마지막 확인 시각 갱신 | ROOM_SEEN_UPDATED |

### 2-1. 방 단계별로 허용되는 쓰기 API

허용되지 않는 단계에서는 `409 INVALID_STATUS`예요(보드는 `409 BOARD_LOCKED`). 단계 확인은 방 행을 잠근 **뒤에** 해요. 조회 API는 모든 단계에서 허용돼요(S-05 리포트와 S-06 다른 멤버의 설문은 설문 마감 후).

| API | SURVEYING (설문 중) | SURVEYING (안건 단계) | PLANNING | REVIEWING | FINALIZED | EXPIRED |
| --- | --- | --- | --- | --- | --- | --- |
| R-05 합류 | O | O | O | O (진행 중인 최종 투표 자격 없음) | O (읽기 전용) | X (410) |
| R-06 나가기 | O | O | O | O | O | O |
| S-02 설문 제출 | O (전 항목) | O (전 항목, 다음 회차부터 반영) | O (선호 활동·피하고 싶은 것만) | O (선호 활동·피하고 싶은 것만) | X | X |
| V-03·V-11 투표·표 취소 | - | O | O (자유 안건만) | O (최종 확정) | X | X |
| V-04 다음 회차 | - | O (설문·자유 안건) | O (자유 안건만) | X | X | X |
| V-10 지금 표로 확정 | - | O (설문·자유 안건) | O (자유 안건만) | X | X | X |
| V-07·V-08 예산 선지 | - | O | X | X | X | X |
| V-09 자유 안건 | X | O | O | X | X | X |
| V-06·P-09 코멘트 | O | O | O | O | X | X |
| P-01~P-07 장소 | X | X | O | X | X | X |
| B-02~B-06 보드 편집 | X | X | O | X (잠김) | X | X |
| C-01 최종 확정 투표 열기 | X | X | O | X | X | X |

**자유 방**은 늘 PLANNING이에요. P-01~P-07(장소), B-02~B-06(보드), M-02~M-07(메모)을 쓸 수 있어요. 설문(S-02~S-06), 자유 안건 열기(V-09), 최종 확정(C-01)은 `409 ROOM_TYPE_NOT_SUPPORTED`예요. 자유 방에는 안건이 생기지 않아서 V-01은 빈 목록이에요. 반대로 조율 방에서 메모 보드(M-01~M-07)를 부르면 `409 ROOM_TYPE_NOT_SUPPORTED`예요.

---

## 3. 인증·사용자

### A-01 회원가입 `POST /api/auth/signup`

- 검증 → 중복 검사 → BCrypt 해시 → 저장. 자동 로그인은 하지 않아요.
- 같은 이메일 동시 가입은 `UNIQUE(email)` 위반 → 409로 바꿔요.

```json
// Request
{
  "email": "minsu@example.com",   // 이메일 형식, 255자 이하
  "name": "민수",                  // 1~50자
  "password": "trip2026!"          // 8~64자, 영문·숫자·특수문자를 모두 포함, 출력 가능한 ASCII만
}

// Response 201
{
  "success": true,
  "code": "USER_CREATED",
  "message": "회원가입이 완료되었습니다.",
  "data": { "userId": 1, "email": "minsu@example.com", "name": "민수", "createdAt": "2026-11-01T10:00:00" }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 형식 오류 (필드별 이유는 `data`) | 400 | INVALID_INPUT |
| 이미 가입된 이메일 | 409 | EMAIL_ALREADY_EXISTS |
| 호출 횟수 초과 | 429 | TOO_MANY_REQUESTS |

### A-02 로그인 `POST /api/auth/login`

- 성공하면 **세션 ID를 새로 발급**하고 `Set-Cookie: SESSION=…`
- 이메일 없음과 비밀번호 틀림은 같은 에러예요.

```json
// Request
{ "email": "minsu@example.com", "password": "trip2026!" }   // password 64자 이하

// Response 200
{ "success": true, "code": "LOGIN_SUCCESS", "data": { "userId": 1, "email": "minsu@example.com", "name": "민수", "createdAt": "2026-11-01T10:00:00" } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 이메일 없음 또는 비밀번호 불일치 | 401 | LOGIN_FAILED |
| 호출 횟수 초과 | 429 | TOO_MANY_REQUESTS |

### A-03 로그아웃 `POST /api/auth/logout`

- 세션 무효화 + 쿠키 삭제. 그 사용자의 SSE 연결도 모두 닫아요.
- 이미 로그아웃된 상태여도 성공이에요.
- **Response `204 No Content`** (본문 없음)

### A-04 내 정보 `GET /api/users/me`

로그인 상태 확인에도 써요.

```json
{ "success": true, "code": "USER_FETCHED", "data": { "userId": 1, "email": "minsu@example.com", "name": "민수", "createdAt": "2026-11-01T10:00:00" } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 로그인 안 됨 | 401 | UNAUTHORIZED |
| 사용자 없음 | 404 | USER_NOT_FOUND |

---

## 4. 여행방

### R-01 여행방 생성 `POST /api/rooms`

| 검증 | 에러 |
| --- | --- |
| 출발일 00:00이 지금부터 24시간 이내 | `400 DEPARTURE_TOO_SOON` |
| 출발일이 1년 넘게 남음 | `400 DEPARTURE_TOO_FAR` |
| 종료일 < 시작일, 또는 여행이 31일 초과 | `400 INVALID_DATE_RANGE` |

- **처리** (한 트랜잭션): 초대 코드(UUID 앞 8자리, 겹치면 최대 10번 재시도) → 방 저장 → 만든 사람을 멤버로 저장 → `schedule_day`를 여행 일수만큼 저장(version 0)
  - 조율 방: SURVEYING, `opinion_deadline_at` = 지금 + 3일과 출발일 00:00 중 이른 시각
  - 자유 방: PLANNING, `opinion_deadline_at` = null
- 이름·여행지는 앞뒤 공백을 지운 뒤 1~50자
- 정원(`max_capacity`)은 10명이에요.

```json
// Request
{ "name": "부산 연말 여행", "destination": "부산", "startDate": "2026-12-24", "endDate": "2026-12-26", "type": "COORDINATED" }
// type: COORDINATED / FREE, 선택. 없으면 COORDINATED

// Response 201, data는 R-03과 같은 모양
{ "success": true, "code": "ROOM_CREATED", "message": "여행방을 만들었습니다.", "data": { } }
```

### R-02 내 방 목록 `GET /api/rooms`

활동 중인 방만(나간 방 제외), 출발일이 가까운 순.

```json
{
  "success": true,
  "code": "ROOMS_FETCHED",
  "data": {
    "rooms": [
      {
        "roomId": 3, "name": "부산 연말 여행", "destination": "부산",
        "startDate": "2026-12-24", "endDate": "2026-12-26",
        "type": "COORDINATED",
        "status": "PLANNING", "memberCount": 4,
        "opinionDeadlineAt": "2026-11-19T21:00:00",   // 자유 방은 null
        "mySurveySubmitted": true
      }
    ]
  }
}
```

### R-03 방 상세 `GET /api/rooms/{roomId}`

`readOnly`는 FINALIZED일 때 true예요. `members`는 남아 있는 멤버만, 들어온 순서대로예요. `myMemberId`는 요청한 사람의 멤버 id라서, 이름이 같은 멤버가 있어도 나를 찾을 수 있어요.

```json
{
  "success": true,
  "code": "ROOM_FETCHED",
  "data": {
    "roomId": 3, "name": "부산 연말 여행", "destination": "부산",
    "startDate": "2026-12-24", "endDate": "2026-12-26",
    "type": "COORDINATED",
    "inviteCode": "K7MP2QXR", "status": "PLANNING", "readOnly": false,
    "myMemberId": 10,
    "opinionDeadlineAt": "2026-11-19T21:00:00",
    "surveyClosedAt": "2026-11-14T10:00:00",
    "finalizedAt": null,
    "members": [
      { "memberId": 10, "name": "민수", "joinedAt": "2026-11-12T21:00:00", "surveySubmitted": true }
    ]
  }
}
```

### R-04 초대 미리보기 `GET /api/rooms/invites/{inviteCode}`

- 로그인 불필요. 합류(R-05)가 거절할 사유를 미리 `joinable: false`와 `notJoinableReason`으로 알려줘요.
- `notJoinableReason`은 아래 순서로 처음 걸리는 하나예요. 이미 멤버였던 사람은 만료·정원과 상관없이 그 사유가 먼저고, 만료·정원은 로그인 여부와 상관없이 로그인보다 먼저 알려줘요(가입까지 마친 뒤에 막히지 않게).

| 순서 | 조건 | `notJoinableReason` |
| --- | --- | --- |
| 1 | 로그인했고 지금 이 방 멤버 | `ALREADY_MEMBER` |
| 2 | 로그인했고 이 방을 나간 적 있음 | `REJOIN_NOT_ALLOWED` |
| 3 | 방이 `EXPIRED` | `ROOM_EXPIRED` |
| 4 | 남은 멤버가 정원(10명)만큼 있음 | `ROOM_CAPACITY_EXCEEDED` |
| 5 | 로그인하지 않음 | `LOGIN_REQUIRED` |
| - | 그 밖 | `null` (`joinable: true`) |

- `surveyRequired`: 조율 방이고 FINALIZED가 아니면 true. 자유 방은 항상 false
- `surveyClosedAt`: 설문이 마감된 시각. 마감 전이거나 자유 방이면 null

```json
{
  "success": true,
  "code": "INVITE_PREVIEW_FETCHED",
  "data": {
    "roomId": 3, "name": "부산 연말 여행", "destination": "부산",
    "startDate": "2026-12-24", "endDate": "2026-12-26",
    "type": "COORDINATED",
    "status": "PLANNING",
    "surveyClosedAt": "2026-11-14T10:00:00",
    "memberCount": 4,
    "joinable": true, "notJoinableReason": null, "surveyRequired": true
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없는 초대 코드 | 404 | INVITE_CODE_NOT_FOUND |
| 호출 횟수 초과 | 429 | TOO_MANY_REQUESTS |

### R-05 합류 `POST /api/rooms/invites/{inviteCode}/join`

- 초대 코드로 방을 잠가서 읽고 → 만료 확인 → 기존 멤버 확인 → **정원 확인**(남은 멤버 10명이면 거절) → 멤버 저장 → 변경 이력
- `surveyRequired`는 R-04와 같은 규칙이에요(자유 방은 false).
- REVIEWING에 들어오면 진행 중인 최종 투표에는 자격이 없어요(안건이 열린 시각 이후에 들어왔기 때문). FINALIZED 방에는 읽기 전용으로 들어와요.
- PLANNING에 들어오면 인원이 늘어 FULL이던 장소가 PARTIAL로 내려갈 수 있어요(확정된 장소는 그대로).

```json
{ "success": true, "code": "ROOM_JOINED", "message": "여행방에 합류했습니다.", "data": { "roomId": 3, "memberId": 12, "surveyRequired": true } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없는 초대 코드 | 404 | INVITE_CODE_NOT_FOUND |
| 만료된 방 | 410 | ROOM_EXPIRED |
| 이미 활동 중인 멤버 | 409 | ALREADY_MEMBER |
| 나간 적이 있는 멤버 | 409 | REJOIN_NOT_ALLOWED |
| 정원(10명) 초과 | 409 | ROOM_CAPACITY_EXCEEDED |

### R-06 나가기 `DELETE /api/rooms/{roomId}/members/me`

한 트랜잭션, 방 잠금 안에서 이 순서로 처리해요.

1. 설문 응답 삭제
2. `left_at = now`
3. 나간 사람의 SSE 연결을 닫는 이벤트 발행 (이 퇴장 때문에 생긴 소식이 본인에게 가지 않게 먼저)
4. 퇴장 변경 이력
5. 설문 마감 판정 (아직 안 낸 멤버가 나가 전원 제출이 되면 마감)
6. 진행 중인 안건 재판정: 내 표 삭제, `total_voter - 1`, 남은 표로 만장일치면 결정. `total_voter`가 0이면 미결
7. 5에서 설문이 마감됐으면 1회차 안건 열기 (6보다 뒤여야 새 안건에서 자격자를 두 번 빼지 않음)
8. 내 장소 반응 삭제

- 남는 것: 이미 결정된 안건의 표, 코멘트, 내가 올린 장소, 내가 놓은 블록
- 다시 들어올 수 없어요(`REJOIN_NOT_ALLOWED`).

```json
{ "success": true, "code": "ROOM_LEFT", "message": "방에서 나갔습니다." }
```

---

## 5. 설문

설문은 **조율 방에만** 있고, 멤버당 1회, 제출 후 수정 불가예요. 자유 방에서 S-02~S-06을 부르면 `409 ROOM_TYPE_NOT_SUPPORTED`예요.

### 5-1. 설문 마감 (내부)

마지막 멤버의 제출(S-02), 아직 안 낸 멤버의 퇴장(R-06), 매분 스케줄러 세 곳에서 방 잠금을 잡은 채 판정해요.

- **마감 조건**: SURVEYING이고, 남은 멤버 전원 제출 **또는** 의견 마감이 지났고 제출 1건 이상
- 의견 마감이 지났는데 제출 0건이면 마감하지 않고 방 `EXPIRED`
- 마감되면 같은 트랜잭션에서 세 항목의 1회차 안건을 열어요(7-1). `total_voter` = 지금 남은 멤버 수(안 낸 멤버도 투표 자격 있음)
- `D-DAY`가 됐으면 스케줄러는 손대지 않고 최종 집계에 맡겨요.

### 5-2. 단계별로 받는 항목

| 방 단계 | 예산·숙소 타입·이동 강도 | 선호 활동·피하고 싶은 것 |
| --- | --- | --- |
| SURVEYING (설문 중) | 필수 | 필수 |
| SURVEYING (안건 단계, 늦게 낸 답) | 필수. 지금 회차에는 넣지 않고 **다음 회차(V-04) 선지를 만들 때** 씀 | 필수 |
| PLANNING, REVIEWING (후발 참여자) | **보내면 400 `INVALID_INPUT`** | 필수 |
| FINALIZED, EXPIRED | 제출 불가 `409 INVALID_STATUS` | |

### S-01 설문 선택지 `GET /api/survey-options`

```json
{
  "success": true,
  "code": "SURVEY_OPTIONS_FETCHED",
  "data": {
    "stayTypes": [
      { "value": "HOTEL", "label": "전문 숙박시설(호텔·리조트)" },
      { "value": "PERSONAL", "label": "독채형(에어비엔비·레지던스)" },
      { "value": "SOCIAL", "label": "교류형(호스텔·게스트하우스)" },
      { "value": "CUSTOM", "label": "특수(전통·이색 숙소)" }
    ],
    "paces": [
      { "value": "RELAXED", "label": "여유롭게(하루 1~3개)" },
      { "value": "NORMAL", "label": "적당히(하루 4~7개)" },
      { "value": "HURRY", "label": "바쁘게(하루 8~10개)" }
    ],
    "actPrefs": [
      { "value": "FOOD", "label": "맛집" },
      { "value": "NATURE", "label": "자연·힐링" },
      { "value": "ACTIVITY", "label": "액티비티·체험" },
      { "value": "SHOPPING", "label": "쇼핑·투어" },
      { "value": "CULTURE", "label": "명소·문화탐방" }
    ],
    "limits": { "budgetMin": 1, "budgetMax": 99999999, "actPrefsMin": 1, "actPrefsMax": 3, "avoidNoteMaxLength": 100 }
  }
}
```

### S-02 설문 제출 `POST /api/rooms/{roomId}/survey`

```json
// Request
{
  "budget": 1000000,               // 1~99,999,999원. 단계에 따라 필수 또는 금지 (5-2)
  "stayType": "HOTEL",             // 단계에 따라 필수 또는 금지
  "pace": "RELAXED",               // 단계에 따라 필수 또는 금지
  "actPrefs": ["FOOD", "NATURE"],  // 1~3개, 중복 불가
  "avoidNote": "해산물 알레르기가 있어요"   // 필수, 1~100자
}

// Response 201
{ "success": true, "code": "SURVEY_SUBMITTED", "data": { "surveyId": 21, "submittedAt": "2026-11-12T21:40:00", "surveyClosed": false } }
```

- 제출하면 커밋 후 SSE `survey.submitted`(`{ "memberId": 11 }`)를 보내요. 마감 전이라 변경 이력이 남지 않을 때도 다른 멤버 화면의 제출 현황(S-04)이 바로 바뀌게 하려고요.

| 에러 | HTTP | code |
| --- | --- | --- |
| 필수값 누락, 범위 밖, 없는 enum, 단계에 맞지 않는 항목 | 400 | INVALID_INPUT |
| 선호 활동 0개·4개 이상·중복 | 400 | INVALID_ACTIVITY_COUNT |
| 이미 제출함 | 409 | ALREADY_SUBMITTED |
| FINALIZED·EXPIRED 방 | 409 | INVALID_STATUS |

### S-03 내 설문 `GET /api/rooms/{roomId}/survey/me`

후발 참여자는 `budget`, `stayType`, `pace`가 `null`이에요.

```json
{
  "success": true,
  "code": "SURVEY_FETCHED",
  "data": {
    "surveyId": 21,
    "budget": 1000000,
    "stayType": { "value": "HOTEL", "label": "전문 숙박시설(호텔·리조트)" },
    "pace": { "value": "RELAXED", "label": "여유롭게(하루 1~3개)" },
    "actPrefs": [ { "value": "FOOD", "label": "맛집" } ],
    "avoidNote": "해산물 알레르기가 있어요",
    "submittedAt": "2026-11-12T21:40:00"
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 제출한 설문이 없음 | 404 | SURVEY_NOT_FOUND |

### S-04 제출 현황 `GET /api/rooms/{roomId}/surveys/status`

마감 전에는 내용 없이 제출 여부만 공개해요.

```json
{
  "success": true,
  "code": "SURVEY_STATUS_FETCHED",
  "data": {
    "closed": false,
    "opinionDeadlineAt": "2026-11-19T21:00:00",
    "activeMemberCount": 4,
    "submittedCount": 3,
    "members": [ { "memberId": 11, "name": "지은", "submitted": false, "submittedAt": null } ]
  }
}
```

### S-05 조율 리포트 `GET /api/rooms/{roomId}/survey/report`

- 설문 마감 후에만. 저장하지 않고 조회할 때마다 계산해요.
- 예산·숙소·이동 강도의 분포와 만장일치 여부는 **마감 전에 낸 답**으로만, 선호 활동과 피하고 싶은 것은 **늦게 낸 답까지 남은 멤버 전원** 것으로 보여줘요.
- 예산은 만원 단위로 반올림해서 비교해요.
- 결정된 값은 리포트가 아니라 V-01·V-02의 안건 결과에 있어요.

```json
{
  "success": true,
  "code": "SURVEY_REPORT_FETCHED",
  "data": {
    "closedAt": "2026-11-14T10:00:00",
    "respondentCount": 4,
    "items": [
      {
        "subject": "BUDGET",
        "unanimous": false,
        "distribution": [ { "memberId": 1, "name": "민수", "value": "1000000" } ]
      }
    ],
    "actPrefs": [ { "value": "FOOD", "label": "맛집", "count": 4 } ],
    "avoidNotes": [ { "memberId": 11, "name": "지은", "value": "해산물 알레르기가 있어요" } ]
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 설문이 아직 마감되지 않음 | 409 | SURVEY_NOT_CLOSED |

### S-06 다른 멤버의 설문 `GET /api/rooms/{roomId}/survey/members/{memberId}`

- 설문이 마감된 뒤, 남아 있는 멤버 한 명이 낸 설문을 봐요. 리포트(S-05)에서 이름을 눌러 그 사람의 답을 볼 때 써요.
- 응답은 S-03과 같은 모양이에요. 후발 참여자는 `budget`, `stayType`, `pace`가 `null`이에요.

```json
{ "success": true, "code": "SURVEY_FETCHED", "data": { /* S-03의 data와 같음 */ } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 볼 멤버가 이 방의 남아 있는 멤버가 아님 | 403 | FORBIDDEN |
| 그 멤버가 설문을 내지 않음 | 404 | SURVEY_NOT_FOUND |
| 설문이 아직 마감되지 않음 | 409 | SURVEY_NOT_CLOSED |
| 자유 방 | 409 | ROOM_TYPE_NOT_SUPPORTED |

---

## 6. 안건·투표·코멘트

안건은 **조율 방에만** 있어요. 네 종류(`subject`)이고 모두 **만장일치·실명**이에요. 설문·자유 안건은 미투표자를 뺀 만장일치로도 확정할 수 있어요(V-10).

| subject | 언제 열리나 | 결과가 바꾸는 것 |
| --- | --- | --- |
| BUDGET, STAY, PACE | 설문 마감 때 자동 (1회차), 이후 V-04 | 셋 다 결정되면 방 PLANNING |
| FINAL_PLAN | C-01 | 동의면 FINALIZED, 반대·미결이면 PLANNING |
| CUSTOM (자유 안건) | V-09 | 기록만 남고 방 상태는 그대로 |

### 6-1. 판정 (내부)

투표(V-03), 퇴장(R-06), 마감 스케줄러에서 방 잠금을 잡은 채 판정해요.

| 시점 | 조건 | 결과 |
| --- | --- | --- |
| 표가 들어올 때 | 표 수 = `total_voter`이고 모두 같은 선지 | RESOLVED |
| 표가 들어올 때 (최종 확정만) | 반대 표가 있음 | 즉시 RESOLVED(반대), 방 PLANNING |
| 마감 시각 (`D-DAY` 전) | 결정되지 않음 | EXPIRED. 설문·자유 안건은 V-04로 다음 회차, 최종 확정은 방 PLANNING |
| `D-DAY` | 설문 안건·최종 확정이 미결정 | 최종 집계 (맨 앞 "기한과 진행 규칙" 4번) |
| 멤버가 V-04로 다음 회차를 열 때 (설문·자유 안건) | 투표 중 | 즉시 EXPIRED, 다음 회차 VOTING |
| 멤버가 V-10으로 확정할 때 (설문·자유 안건) | 자격자 과반이 투표했고 낸 표가 모두 같음. 투표 중이거나, 미결이지만 다음 회차가 아직 없음 | RESOLVED. 설문 세 항목이 모두 결정되면 방 PLANNING |
| 퇴장으로 `total_voter`가 0 | - | EXPIRED |

- 투표 자격: 안건이 열린 시각(`created_at`)까지 들어온 멤버
- 안건 결정과 방 상태 변경은 같은 트랜잭션이에요.

### V-01 안건 목록 `GET /api/rooms/{roomId}/agendas`

투표 중인 것은 마감 임박 순, 끝난 것은 최근 순이에요.

```json
{
  "success": true,
  "code": "AGENDAS_FETCHED",
  "data": {
    "agendas": [
      {
        "agendaId": 3, "subject": "BUDGET", "round": 1, "title": "예산을 정해주세요",
        "status": "VOTING", "deadlineAt": "2026-11-15T21:00:00",
        "totalVoter": 4, "votedCount": 2,
        "eligible": true,        // 내게 투표 자격이 있는지
        "myOptionId": 91,        // 내가 고른 선지
        "resolvedOption": null,  // 결정되면 { "optionId", "label", "value" }
        "acceptableOptionId": null // 지금 V-10으로 확정할 수 있는 선지. 없으면 null
      }
    ]
  }
}
```

### V-02 안건 상세 `GET /api/rooms/{roomId}/agendas/{agendaId}`

```json
{
  "success": true,
  "code": "AGENDA_FETCHED",
  "data": {
    "agendaId": 33, "subject": "BUDGET", "round": 2, "title": "예산을 정해주세요",
    "status": "VOTING", "deadlineAt": "2026-11-15T12:00:00",
    "totalVoter": 4, "votedCount": 2, "eligible": true, "myOptionId": 91,
    "acceptableOptionId": null,   // 4명 중 2표라 과반이 아님. 3표가 같으면 그 선지 id
    "options": [
      {
        "optionId": 91, "label": "100만원", "value": "1000000", "voteCount": 2,
        "voters": [ { "memberId": 10, "name": "민수" }, { "memberId": 11, "name": "지은" } ],
        "proposedBy": null                                  // 설문에서 나온 선지
      },
      {
        "optionId": 92, "label": "150만원", "value": "1500000", "voteCount": 0,
        "voters": [],
        "proposedBy": { "memberId": 10, "name": "민수" }   // 멤버가 추가한 예산 선지
      }
    ]
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |

### V-03 투표·표 바꾸기 `PUT /api/rooms/{roomId}/agendas/{agendaId}/vote`

- 조건: 활동 멤버, 투표 자격자, 안건 VOTING이고 마감 전, 방 단계가 맞음(2-1)
- 최종 확정에서 **반대할 때는 `comment` 필수**(1~500자). 같은 트랜잭션에서 안건 코멘트로 저장해요.
- 방 잠금 → 검사 → 내 표 저장 또는 변경 → 판정 → 커밋 후 SSE

```json
// Request
{ "optionId": 91, "comment": null }

// Response 200, data는 V-02 모양
{ "success": true, "code": "VOTE_SAVED", "message": "투표했습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| optionId 누락, comment 500자 초과 | 400 | INVALID_INPUT |
| 다른 안건의 선지 | 400 | OPTION_NOT_IN_AGENDA |
| 최종 확정 반대인데 코멘트 없음 | 400 | REJECT_COMMENT_REQUIRED |
| 안건이 열린 뒤 들어온 멤버 | 403 | NOT_ELIGIBLE_VOTER |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 이미 끝났거나 마감 시각이 지남 | 409 | AGENDA_CLOSED |
| 방 단계가 맞지 않음 | 409 | INVALID_STATUS |

### V-11 내 표 취소 `DELETE /api/rooms/{roomId}/agendas/{agendaId}/vote`

- 조건은 V-03과 같아요: 활동 멤버, 투표 자격자, 안건 VOTING이고 마감 전, 방 단계가 맞음(2-1)
- 방 잠금 → 검사 → 내 표 삭제 → 커밋 후 SSE `vote.updated`
- 낸 표가 없어도 성공이에요(멱등). 이때는 아무것도 바꾸지 않고 SSE도 보내지 않아요.
- 표가 줄어드는 것이라 판정을 다시 하지 않고, 변경 이력에 남기지 않아요. 최종 확정에서 반대한 표는 그 자리에서 안건이 끝나므로 취소할 수 없어요(`AGENDA_CLOSED`).

```json
// Request 본문 없음

// Response 200, data는 취소 후의 V-02 모양 (myOptionId = null)
{ "success": true, "code": "VOTE_DELETED", "message": "투표를 취소했습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 안건이 열린 뒤 들어온 멤버 | 403 | NOT_ELIGIBLE_VOTER |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 이미 끝났거나 마감 시각이 지남 | 409 | AGENDA_CLOSED |
| 방 단계가 맞지 않음 | 409 | INVALID_STATUS |

### V-04 다음 회차 열기 `POST /api/rooms/{roomId}/agendas/{agendaId}/next-round`

- 대상: 미결(EXPIRED)로 끝났거나 아직 투표 중(VOTING)인 설문 안건 또는 자유 안건, 그 주제(자유 안건은 같은 제목)의 가장 최근 회차. 결정된(RESOLVED) 안건은 열 수 없고, 최종 확정은 C-01로 다시 열어요.
- 투표 중이면 기한을 기다리지 않고 지금 회차를 미결로 닫은 뒤 다음 회차를 열어요. 지금 회차의 표는 기록으로 남고 다음 회차로 넘어가지 않아요. 활동 기록은 닫은 멤버를 행위자로 "○회차: 정하지 못하고 마감됐어요"(`AGENDA_EXPIRED`) 다음에 "○회차 투표가 열렸어요"가 남아요.
- 방 단계: 설문 안건은 SURVEYING, 자유 안건은 SURVEYING·PLANNING
- 자동으로 열리지 않고 **멤버가 직접** 열어요. 아무도 안 열면 `D-DAY`에 직전 회차 표로 집계돼요.
- 새 회차: `round + 1`, `total_voter` = 지금 남은 멤버 수, 마감 = 지금 + 7일(최대 `D-DAY`)
- 선지: 남은 멤버의 설문 답(늦게 낸 답 포함) + 직전 회차에 남은 멤버가 추가한 예산 선지. 자유 안건은 직전 회차 선지 그대로
- 두 명이 동시에 눌러도 두 번째는 409. `UNIQUE(plan_room_id, subject, title, round)`가 마지막 방어선

```json
// Response 201, data는 새 안건의 V-02 모양
{ "success": true, "code": "AGENDA_ROUND_OPENED", "message": "다음 회차 투표를 열었습니다.", "data": { } }

// 이미 열렸을 때
{ "success": false, "code": "AGENDA_ALREADY_REOPENED", "message": "이미 다음 회차가 열렸습니다.", "data": { "agendaId": 34 } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 최종 확정이거나 이미 결정됨(RESOLVED) | 409 | AGENDA_NOT_REOPENABLE |
| 이미 다음 회차가 열림 (`data.agendaId`) | 409 | AGENDA_ALREADY_REOPENED |
| `D-DAY`가 지남 | 409 | AGENDA_DEADLINE_PASSED |
| 방 단계가 맞지 않음 | 409 | INVALID_STATUS |

### V-05·V-06 안건 코멘트 `GET`·`POST /api/rooms/{roomId}/agendas/{agendaId}/comments`

- 목록은 오래된 순이에요.
- 작성은 방을 잠그지 않고, 변경 이력에 남기지 않아요. 커밋 후 SSE `comment.created`만 보내요.
- 작성 가능한 단계: SURVEYING, PLANNING, REVIEWING

```json
// POST Request
{ "body": "150은 좀 부담돼요" }   // 1~500자

// POST Response 201
{ "success": true, "code": "COMMENT_CREATED", "message": "코멘트를 남겼습니다.", "data": { "commentId": 7, "memberId": 11, "name": "지은", "body": "150은 좀 부담돼요", "createdAt": "2026-11-14T03:00:00" } }

// GET Response 200
{ "success": true, "code": "COMMENTS_FETCHED", "data": { "comments": [ { "commentId": 7, "memberId": 11, "name": "지은", "body": "150은 좀 부담돼요", "createdAt": "2026-11-14T03:00:00" } ] } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| body가 비었거나 500자 초과 | 400 | INVALID_INPUT |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 방 단계가 맞지 않음 (POST) | 409 | INVALID_STATUS |

### V-07 예산 선지 추가 `POST /api/rooms/{roomId}/agendas/{agendaId}/options`

- 조건: 방 SURVEYING, 예산 안건이 VOTING이고 마감 전, 투표 자격자, **회차마다 1인 1개**(내 선지를 지우면 다시 추가 가능)
- 금액은 만원 단위로 반올림해 저장하고, 반올림한 값으로 중복을 확인해요. `label`("120만원")은 서버가 만들어요.
- 기존 표는 그대로예요. 변경 이력에 남기지 않아요.

```json
// Request
{ "amount": 1200000 }   // 1~99,999,999원

// Response 201, data는 V-02 모양
{ "success": true, "code": "OPTION_CREATED", "message": "선지를 추가했습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| amount 누락·범위 밖 | 400 | INVALID_INPUT |
| 투표 자격 없음 | 403 | NOT_ELIGIBLE_VOTER |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 예산 안건이 아님 | 409 | OPTION_NOT_ADDABLE |
| 이미 끝났거나 마감 시각이 지남 | 409 | AGENDA_CLOSED |
| 이 회차에 이미 선지를 추가함 | 409 | OPTION_ADD_LIMIT_EXCEEDED |
| 같은 금액의 선지가 이미 있음 | 409 | OPTION_ALREADY_EXISTS |
| 방이 SURVEYING이 아님 | 409 | INVALID_STATUS |

### V-08 예산 선지 삭제 `DELETE /api/rooms/{roomId}/agendas/{agendaId}/options/{optionId}`

- 조건: 방 SURVEYING, 예산 안건이 VOTING이고 마감 전, **내가 추가한 선지**, **다른 사람의 표가 없음**
- 그 선지에 있던 **내 표도 같이 지워요.** 이 삭제로는 결정이 일어나지 않아 판정을 다시 하지 않아요.

```json
// Response 200, data는 삭제 후의 V-02 모양
{ "success": true, "code": "OPTION_DELETED", "message": "선지를 삭제했습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 없거나 다른 안건의 선지 | 404 | OPTION_NOT_FOUND |
| 내가 추가한 선지가 아님 (설문 선지 포함) | 403 | NOT_OPTION_OWNER |
| 다른 사람의 표가 있음 (`data.voteCount`) | 409 | OPTION_HAS_VOTES |
| 이미 끝났거나 마감 시각이 지남 | 409 | AGENDA_CLOSED |
| 방이 SURVEYING이 아님 | 409 | INVALID_STATUS |

### V-09 자유 안건 열기 `POST /api/rooms/{roomId}/agendas`

- **목적**: 설문 항목 밖의 것(예: "둘째 날 저녁 뭐 먹을까")을 멤버가 직접 투표로 정해요.
- 조건: 설문이 마감된 SURVEYING(안건 단계) 또는 PLANNING. 설문 마감 전에는 열 수 없어요(설문 0건으로 방이 만료될 때 투표 중인 자유 안건이 남지 않게).
- 제목: 앞뒤 공백을 지운 뒤 1~50자. 같은 제목의 자유 안건이 이미 있으면 409. 이어서 하려면 V-04로 다음 회차를 열어요.
- 선지: 2~5개, 각 1~50자, 중복 불가
- 마감: 지금 + 7일, 최대 `D-DAY`. 기한이 지나면 미결이고, `D-DAY` 집계 대상이 아니에요.
- 결과는 기록만 남고 방 상태를 바꾸지 않아요. 최종 확정 투표(C-01)를 열거나 방이 만료되면 투표 중인 자유 안건은 미결로 끝나요.

```json
// Request
{ "title": "둘째 날 저녁", "options": ["돼지국밥", "회", "밀면"] }

// Response 201, data는 V-02 모양 (subject = "CUSTOM")
{ "success": true, "code": "AGENDA_CREATED", "message": "안건을 열었습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 제목·선지 형식 오류, 선지 중복 | 400 | INVALID_INPUT |
| 같은 제목의 자유 안건이 있음 (`data.agendaId`) | 409 | AGENDA_TITLE_DUPLICATED |
| `D-DAY`가 지남 | 409 | AGENDA_DEADLINE_PASSED |
| 설문 마감 전이거나 PLANNING이 아님 | 409 | INVALID_STATUS |
| 자유 방 | 409 | ROOM_TYPE_NOT_SUPPORTED |

### V-10 지금 표로 확정 `POST /api/rooms/{roomId}/agendas/{agendaId}/accept`

- **목적**: 한 명이 투표하지 않아 결정이 계속 미뤄지는 일을 막아요. 투표한 사람끼리는 모두 같은 걸 골랐을 때, 기다리지 않고 그 선지로 확정하거나(V-10) 다음 회차를 열어(V-04) 계속 정할지 멤버가 골라요.
- 조건
  - 설문 안건(BUDGET·STAY·PACE) 또는 자유 안건. 최종 확정(FINAL_PLAN)은 지금 규칙 그대로예요.
  - 자격자(`total_voter`)의 **과반이 투표**했고(4명이면 3표 이상), **낸 표가 모두 같은 선지**
  - 투표 중(VOTING)이거나, 미결(EXPIRED)이지만 **다음 회차가 아직 없는** 가장 최근 회차
  - `D-DAY` 전. `D-DAY`부터는 설문 안건을 최종 집계가 정해요.
  - 방 단계: 설문 안건은 SURVEYING, 자유 안건은 SURVEYING·PLANNING (V-04와 같음)
  - 활동 멤버 누구나 누를 수 있어요. 미결 회차에 남은, 방을 나간 멤버의 표는 세지 않아요.
- 확정할 수 있는 선지는 V-01·V-02의 `acceptableOptionId`로 미리 알 수 있어요. 프론트는 이 값이 있을 때만 "○○로 정하기" 버튼을 보여요.
- 방 잠금 → 검사 → 확정 → 설문 세 항목이 모두 결정되면 방 PLANNING(조율 완료 기록) → 커밋 후 `activity`(결정)와 `vote.updated`
- 다음 회차 열기(V-04)와 동시에 누르면 방 잠금으로 한 쪽만 처리돼요.

```json
// Request 본문 없음

// Response 200, data는 V-02 모양 (status = RESOLVED)
{ "success": true, "code": "AGENDA_ACCEPTED", "message": "이 결과로 확정했습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 안건 | 404 | AGENDA_NOT_FOUND |
| 최종 확정 안건, 또는 과반이 안 되거나 표가 갈림 | 409 | AGENDA_NOT_ACCEPTABLE |
| 이미 결정됨 | 409 | AGENDA_CLOSED |
| 이미 다음 회차가 열림 (`data.agendaId`) | 409 | AGENDA_ALREADY_REOPENED |
| `D-DAY`가 지남 | 409 | AGENDA_DEADLINE_PASSED |
| 방 단계가 맞지 않음 | 409 | INVALID_STATUS |

### C-01 최종 확정 투표 열기 `POST /api/rooms/{roomId}/final-review`

- 조건: 방 PLANNING (PLANNING은 설문 세 항목이 모두 결정됐을 때만 될 수 있어서, 이것만 보면 돼요)
- 처리 (방 잠금 안에서)
  1. `FINAL_PLAN` 안건 생성: `round` = 기존 최대 + 1, 선지 동의(AGREE)·반대(REJECT), `total_voter` = 남은 멤버 수, 마감 = 지금 + 7일(최대 `D-DAY`)
  2. 투표 중인 자유 안건을 미결로 끝냄
  3. 방 REVIEWING (보드·장소 편집 잠김)
  4. 연 사람의 동의 표를 넣고 판정. 혼자인 방은 여기서 바로 FINALIZED

```json
// Response 201, data는 V-02 모양
{
  "success": true,
  "code": "FINAL_REVIEW_OPENED",
  "message": "최종 확정 투표를 열었습니다.",
  "data": {
    "agendaId": 40, "subject": "FINAL_PLAN", "round": 1, "title": "이 계획으로 확정할까요?",
    "status": "VOTING", "deadlineAt": "2026-11-22T12:00:00",
    "totalVoter": 4, "votedCount": 1, "eligible": true, "myOptionId": 120,
    "options": [
      { "optionId": 120, "label": "동의", "value": "AGREE", "voteCount": 1, "voters": [ { "memberId": 10, "name": "민수" } ], "proposedBy": null },
      { "optionId": 121, "label": "반대", "value": "REJECT", "voteCount": 0, "voters": [], "proposedBy": null }
    ]
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| `D-DAY`가 지남 | 409 | AGENDA_DEADLINE_PASSED |
| 방이 PLANNING이 아님 | 409 | INVALID_STATUS |
| 자유 방 | 409 | ROOM_TYPE_NOT_SUPPORTED |

**최종 확정 투표의 결과**

| 일어난 일 | 안건 | 방 |
| --- | --- | --- |
| 전원 동의 | RESOLVED(동의) | FINALIZED, `finalized_at` 기록. 이후 쓰기는 합류·나가기만 |
| 누군가 반대 (코멘트 필수) | 즉시 RESOLVED(반대) | PLANNING. 고친 뒤 C-01로 다음 회차 |
| 마감 (`D-DAY` 전), 전원 동의 안 됨 | EXPIRED | PLANNING |
| `D-DAY`, 반대 없이 표 있음 | RESOLVED(동의) | FINALIZED (낸 표 기준) |
| `D-DAY`, 반대가 있거나 표 없음 | RESOLVED(반대) 또는 EXPIRED | 방 `EXPIRED` (`D-DAY`부터는 다시 열 수 없음) |
| 투표 중 미투표자가 나가 남은 사람이 모두 동의한 상태 | RESOLVED(동의) | FINALIZED |

---

## 7. 장소 후보·칸반

장소는 투표가 아니라 **반응이 쌓이는 칸반**이에요. 장소에는 안건이 없어요.

**자유 방**은 전원 동의 절차가 없어서, 올리는 순간 확정(`CONFIRMED`)돼요. 그래서 반응(P-04·P-05)은 `409 PLACE_ALREADY_CONFIRMED`이고, 확정(P-06)은 같은 성공 응답만 돌려줘요. 삭제(P-07)는 일정에 들어 있지 않은 장소면 확정돼도 할 수 있어요.

### 7-1. 반응과 칸

- 반응은 멤버마다 장소 하나에 하나: 가고 싶어요(`WANT`) / 별로예요(`NOPE`) / 미응답(`ABSTAIN`). 등록한 사람은 `WANT`로 시작해요.
- `ABSTAIN`은 투표 기한이 지났을 때 서버만 붙여요(7-3). 멤버가 직접 고를 수는 없어요.
- 칸은 저장하지 않고 조회할 때 계산해요. `n` = 남은 멤버 수, WANT 수 = 그 장소의 `WANT` 반응 수

| 칸 | 조건 | 화면 글자 |
| --- | --- | --- |
| CONFIRMED | `confirmed_at` 있음 | 확정 |
| FULL | WANT 수 ≥ n → "확정하기" 버튼 | 다 같이 가고 싶어요 |
| PARTIAL | WANT 수 ≥ 2 | 몇 명이 좋아해요 |
| COMPLEMENT | 그 밖 | 한 명만 원해요 |

- 멤버가 늘거나 줄면 같은 장소라도 칸이 바뀌어요. 확정된 장소는 그대로예요.
- 반응이 바뀔 때마다 SSE `place.agreement_changed`를 보내고, **칸까지 바뀐 경우에만** 변경 이력(`PLACE_STAGE_CHANGED`)을 남겨요.

### 7-2. 장소 종류 (`category`)

Google `placeType`을 우리 5종으로 묶은 값이에요. 저장하지 않고 응답을 만들 때 계산해요. 분류표에 없는 종류면 `null`이에요.

| value | label | Google 종류 예 |
| --- | --- | --- |
| FOOD | 맛집 | restaurant, cafe, bakery, bar, `*_restaurant` |
| NATURE | 자연·힐링 | park, beach, hiking_area, garden, spa |
| ACTIVITY | 액티비티·체험 | amusement_park, zoo, water_park, ski_resort |
| SHOPPING | 쇼핑·투어 | market, shopping_mall, department_store, `*_store` |
| CULTURE | 명소·문화탐방 | tourist_attraction, museum |

### 7-3. 투표 기한과 확정 조건 (조율 방)

한 명이 반응하지 않아 장소가 계속 확정되지 못하는 일을 막으려고, 후보마다 투표 기한(`votingDeadlineAt`)을 둬요. 자유 방은 올리는 순간 확정이라 기한이 없어요(`null`).

- **기한**: 등록 시점부터 출발 시각(시작일 00:00)까지 남은 시간의 1/3. 6시간보다 짧으면 6시간, 7일보다 길면 7일로 맞추고, 출발 시각을 넘지 않게 잘라요.
- **최종 확정 투표 중에는 기한이 멈춰요**: REVIEWING에서는 반응과 확정이 막혀 있어서, 방이 PLANNING으로 돌아올 때 REVIEWING에 머문 시간만큼 미확정·미처리 후보의 기한을 뒤로 미뤄요(출발 시각까지, 기존 기한보다 줄이지 않음).
- **기한이 지나면** (매분 스케줄러): 아직 반응하지 않은 남은 멤버에게 `ABSTAIN`을 붙이고 `deadlineProcessedAt`을 기록해요. 변경 이력(`PLACE_DEADLINE_PROCESSED`, 행위자 시스템)을 남기지만 **자동으로 확정하지는 않아요**. 처리 뒤에도 `ABSTAIN`인 멤버는 `WANT`·`NOPE`로 답하거나 반응을 지울 수 있어요.

| 시점 | 확정 조건 (P-06, `canConfirm`) | 부족할 때 |
| --- | --- | --- |
| 미응답 처리 전 (`deadlineProcessedAt = null`) | 남은 멤버 **전원이 `WANT`** | `409 NOT_FULLY_AGREED` |
| 미응답 처리 후 | 실제 응답자(`WANT` + `NOPE`, `ABSTAIN` 제외)가 **최소 2명**(1인 방은 1명) 이상이고, **`WANT` × 2 > 응답자 수** (과반 초과, 동점은 안 됨) | 응답자가 모자라면 `409 INSUFFICIENT_RESPONDERS`, 과반이 아니면 `409 MAJORITY_NOT_REACHED` |

칸(`stage`) 계산은 기한과 상관없이 7-1 그대로예요. 지금 확정할 수 있는지는 응답의 `canConfirm`으로 알 수 있어요.

### P-01 장소 검색 `GET /api/rooms/{roomId}/places/search?query=시장&pageToken=`

- 조건: PLANNING, 검색어 2~50자
- 서버가 Google Places 텍스트 검색을 불러요(타임아웃 3초, 트랜잭션 없음). 이미 올라온 장소는 `alreadyRegistered: true`
- `placeTypeLabel`(Google 한글 분류명)과 `googleMapsUrl`(사진·리뷰는 Google 지도에서 확인)을 함께 줘요. 없으면 null

```json
{
  "success": true,
  "code": "PLACES_SEARCHED",
  "data": {
    "places": [
      {
        "googlePlaceId": "ChIJ...", "name": "광장 시장", "address": "…",
        "placeType": "market", "placeTypeLabel": "시장",
        "googleMapsUrl": "https://maps.google.com/?cid=…",
        "alreadyRegistered": false
      }
    ],
    "nextPageToken": "Aap_uE…"
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 검색어가 2~50자가 아님 | 400 | INVALID_INPUT |
| 방이 PLANNING이 아님 | 409 | INVALID_STATUS |
| 호출 횟수 초과 | 429 | TOO_MANY_REQUESTS |
| Google 오류 | 502 | PLACES_API_ERROR |

### P-02 후보 등록 `POST /api/rooms/{roomId}/place-candidates`

1. 짧은 읽기 트랜잭션에서 활동 멤버·PLANNING·**한도·중복**까지 확인 (Google은 유료라, 어차피 거절될 요청은 부르지 않음)
2. **트랜잭션 밖에서** Google 장소 상세 조회 → 이름·주소·타입·지도 링크는 클라이언트 값이 아니라 이 결과로 저장 (사진은 저장하지 않음)
3. 방 잠금 → 멤버·단계·한도(여행 일수 × 10)·중복을 다시 확인 → 저장(조율 방은 투표 기한 계산, 7-3) + 등록한 사람의 `WANT` 반응 → 자유 방이면 바로 확정 → 변경 이력
- 사용자별 분당 30회 제한이 있어요.

```json
// Request
{ "googlePlaceId": "ChIJ..." }   // 255자 이하

// Response 201, data는 P-03의 후보 항목 하나
{ "success": true, "code": "PLACE_CANDIDATE_CREATED", "message": "장소 후보를 올렸습니다.", "data": { } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| googlePlaceId 누락 | 400 | INVALID_INPUT |
| Google에 없는 장소 | 404 | PLACE_NOT_FOUND |
| 이미 올라온 장소 (`data.placeId`) | 409 | PLACE_ALREADY_REGISTERED |
| 후보 수 한도 초과 (`data.limit`) | 409 | PLACE_LIMIT_EXCEEDED |
| 방이 PLANNING이 아님 | 409 | INVALID_STATUS |
| 호출 횟수 초과 | 429 | TOO_MANY_REQUESTS |
| Google 오류 | 502 | PLACES_API_ERROR |

### P-03 칸반 보드 `GET /api/rooms/{roomId}/place-candidates`

칸(확정 → 전체 → 부분 → 여집합), 같은 칸은 가고 싶어요가 많은 순, 같으면 먼저 올린 순이에요.

```json
{
  "success": true,
  "code": "PLACE_CANDIDATES_FETCHED",
  "data": {
    "activeMemberCount": 4,
    "limit": 30,
    "candidates": [
      {
        "placeId": 9,
        "googlePlaceId": "ChIJ...",
        "name": "광장 시장",
        "address": "…",
        "placeType": "market",
        "category": { "value": "SHOPPING", "label": "쇼핑·투어" },   // 분류표에 없으면 null
        "stage": "PARTIAL",
        "agreeCount": 3,                                               // WANT 수
        "agreedBy": [ { "memberId": 1, "name": "민수" } ],
        "nopeCount": 1,
        "nopedBy": [ { "memberId": 4, "name": "길동" } ],
        "suggestedBy": { "memberId": 1, "name": "민수" },
        "confirmedAt": null,
        "abstainCount": 0,                                             // 미응답(ABSTAIN) 수
        "votingDeadlineAt": "2026-11-18T15:40:00",                     // 자유 방은 null
        "deadlineProcessedAt": null,                                   // 미응답 처리 전이면 null
        "canConfirm": false,                                           // 지금 P-06으로 확정할 수 있는지
        "commentCount": 2
      }
    ]
  }
}
```

### P-04 내 반응 정하기 `PUT /api/rooms/{roomId}/place-candidates/{placeId}/reaction`

### P-05 내 반응 지우기 `DELETE /api/rooms/{roomId}/place-candidates/{placeId}/reaction`

- 조건: PLANNING, 확정 전 장소
- 방 잠금 → 내 반응 저장·변경(P-04) 또는 삭제(P-05). 같은 값이면 아무것도 안 함 → 칸 재계산
- 응답은 사이드바를 바로 갱신할 수 있게 P-10 모양이에요.

```json
// P-04 Request
{ "reaction": "WANT" }   // WANT / NOPE (ABSTAIN은 보낼 수 없음)

// Response 200, data는 P-10 모양
{ "success": true, "code": "PLACE_REACTION_SAVED", "data": { } }   // P-05는 PLACE_REACTION_DELETED
```

| 에러 | HTTP | code |
| --- | --- | --- |
| reaction 누락, 없는 값 (P-04) | 400 | INVALID_INPUT |
| `ABSTAIN`을 보냄 (P-04) | 400 | INVALID_PLACE_REACTION |
| 없거나 다른 방의 장소 후보 | 404 | PLACE_CANDIDATE_NOT_FOUND |
| 확정된 장소 | 409 | PLACE_ALREADY_CONFIRMED |
| 방이 PLANNING이 아님 | 409 | INVALID_STATUS |

### P-06 확정하기 `POST /api/rooms/{roomId}/place-candidates/{placeId}/confirm`

- 조건: PLANNING, 7-3의 확정 조건(투표 기한 전에는 남은 멤버 **전원이 WANT**, 미응답 처리 뒤에는 **응답자 과반**). 누르는 사람은 아무나
- 방 잠금 후 인원과 반응을 **다시 세어** 확인해요(그 사이 누가 들어오거나 취소했을 수 있어서). 나간 멤버의 반응은 세지 않아요.
- 이미 확정이면 같은 성공 응답(멱등), 기록은 한 번만 남아요.
- 확정은 취소할 수 없어요.

```json
{ "success": true, "code": "PLACE_CONFIRMED", "data": { "placeId": 42, "confirmedAt": "2026-11-15T11:00:00" } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 장소 후보 | 404 | PLACE_CANDIDATE_NOT_FOUND |
| 미응답 처리 전, 전원이 원하지 않음 (`data.agreeCount`, `data.activeMemberCount`) | 409 | NOT_FULLY_AGREED |
| 미응답 처리 후, 응답자가 최소 수보다 적음 (`data.wantCount`, `data.respondedCount`, `data.minResponders`) | 409 | INSUFFICIENT_RESPONDERS |
| 미응답 처리 후, 응답자 과반이 원하지 않음 (`data`는 위와 같음) | 409 | MAJORITY_NOT_REACHED |
| 방이 PLANNING이 아님 | 409 | INVALID_STATUS |

### P-07 후보 삭제 `DELETE /api/rooms/{roomId}/place-candidates/{placeId}`

- 조건: PLANNING, **누구나**
  - 조율 방: 확정 전 장소만 (확정된 장소는 블록이 가리킬 수 있어 지우지 않음)
  - 자유 방: 모든 장소가 확정이라 확정돼도 지울 수 있어요. 대신 일정 블록이 가리키면 `409 PLACE_IN_SCHEDULE` (일정에서 먼저 빼야 함)
- 반응·코멘트·후보를 완전히 지워요. 같은 장소를 다시 올리면 새 id가 생겨요.
- 후보 행을 잠가서 저장 중인 코멘트가 끝날 때까지 기다려요.

```json
{ "success": true, "code": "PLACE_CANDIDATE_DELETED", "message": "장소 후보를 삭제했습니다." }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 장소 후보 | 404 | PLACE_CANDIDATE_NOT_FOUND |
| 확정된 장소 (조율 방) | 409 | PLACE_ALREADY_CONFIRMED |
| 일정에 들어 있는 장소 (자유 방) | 409 | PLACE_IN_SCHEDULE |
| 방이 PLANNING이 아님 | 409 | INVALID_STATUS |

### P-08·P-09 장소 코멘트 `GET`·`POST /api/rooms/{roomId}/place-candidates/{placeId}/comments`

V-05·V-06과 요청·응답이 같아요. 삭제와 겹쳐 후보가 사라진 뒤 저장하려 하면 `404 PLACE_CANDIDATE_NOT_FOUND`예요.

### P-10 장소 상세 (사이드바) `GET /api/rooms/{roomId}/place-candidates/{placeId}`

- `reactions`: 남은 멤버 **전원**의 반응. 아직 안 고른 멤버는 `reaction: null`, 기한이 지나 미응답 처리된 멤버는 `ABSTAIN`(미응답)이에요. 프론트가 내 `memberId`로 "나는 여기"를 표시해요.
- `abstainCount`, `votingDeadlineAt`, `deadlineProcessedAt`, `canConfirm`은 P-03과 같은 뜻이에요(7-3).
- 코멘트 목록은 P-08, 피하고 싶은 것은 S-05의 `avoidNotes`를 함께 불러요.

```json
{
  "success": true,
  "code": "PLACE_CANDIDATE_FETCHED",
  "data": {
    "placeId": 43,
    "googlePlaceId": "ChIJ...",
    "name": "해동용궁사",
    "category": { "value": "CULTURE", "label": "명소·문화탐방" },
    "address": "…",
    "googleMapsUrl": "https://maps.google.com/?cid=…",   // 사진·리뷰는 이 링크로 봐요. 없으면 null
    "stage": "PARTIAL",
    "agreeCount": 2,
    "activeMemberCount": 4,
    "suggestedBy": { "memberId": 10, "name": "민수" },
    "registeredAt": "2026-11-16T15:40:00",
    "confirmedAt": null,
    "reactions": [
      { "memberId": 10, "name": "민수", "reaction": { "value": "WANT", "label": "가고 싶어요" } },
      { "memberId": 12, "name": "현우", "reaction": { "value": "NOPE", "label": "별로예요" } },
      { "memberId": 13, "name": "서연", "reaction": null },
      { "memberId": 14, "name": "지호", "reaction": { "value": "ABSTAIN", "label": "미응답" } }
    ],
    "commentCount": 0,
    "abstainCount": 1,
    "votingDeadlineAt": "2026-11-18T15:40:00",
    "deadlineProcessedAt": "2026-11-18T15:41:00",
    "canConfirm": false
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 없거나 다른 방의 장소 후보 | 404 | PLACE_CANDIDATE_NOT_FOUND |

장소 사진은 따로 내려주지 않아요. 사진·리뷰는 P-01·P-10의 `googleMapsUrl`로 Google 지도에서 봐요.

---

## 7A. 메모 보드 (자유 방)

자유 방에서 설문·안건 대신 쓰는 보드예요. 방마다 하나이고, 메모 카테고리와 그 안의 메모로 이뤄져요. 조율 방에서 부르면 `409 ROOM_TYPE_NOT_SUPPORTED`예요.

| 규칙 | 내용 |
| --- | --- |
| 권한 | 같은 방의 활동 멤버면 **누구나** 다른 사람이 만든 카테고리·메모도 고치고 지울 수 있어요 (만든 사람이 나가도 정리할 수 있게). 나간 멤버의 이름은 그대로 보여요 |
| 개수 | 방마다 카테고리 10개, 카테고리마다 메모 50개 |
| 길이 | 카테고리 이름 30자, 메모 500자. 앞뒤 공백을 지운 뒤 비면 400 |
| 순서 | 추가하면 맨 뒤. 순서값은 서버가 정하고 응답에는 목록 순서로만 보여요 (끌어서 순서 바꾸기는 아직 없음) |
| 동시성 | 쓰기는 방을 잠근 뒤 처리해요. 메모 내용 수정(M-06)은 메모의 `version`으로 낡은 화면을 막아요 |
| 기록 | 쓰기마다 변경 이력 한 건(`MEMO_BOARD_CHANGED`, 대상 `MEMO_CATEGORY`·`MEMO`) → 커밋 후 SSE `activity` |
| 삭제 | 카테고리를 지우면 안의 메모도 함께 지워요 |

### M-01 메모 보드 `GET /api/rooms/{roomId}/memo-board`

```json
{
  "success": true,
  "code": "MEMO_BOARD_FETCHED",
  "data": {
    "categories": [
      {
        "categoryId": 1, "name": "준비물",
        "createdBy": { "memberId": 10, "name": "민수" },
        "createdAt": "2026-11-28T10:00:00", "modifiedAt": "2026-11-28T10:00:00",
        "memos": [
          {
            "memoId": 5, "categoryId": 1, "content": "보조배터리",
            "writtenBy": { "memberId": 11, "name": "지은" },
            "createdAt": "2026-11-28T10:05:00", "modifiedAt": "2026-11-28T10:05:00",
            "version": 0      // 처음 0, 내용이 바뀔 때마다 +1. M-06에 그대로 보냄
          }
        ]
      }
    ]
  }
}
```

### M-02·M-03 메모 카테고리 추가·이름 수정

- `POST /api/rooms/{roomId}/memo-categories` → `201 MEMO_CATEGORY_CREATED`
- `PATCH /api/rooms/{roomId}/memo-categories/{categoryId}` → `200 MEMO_CATEGORY_UPDATED`

```json
// Request
{ "name": "준비물" }   // 1~30자

// Response, data는 M-01의 categories 항목 하나
{ "success": true, "code": "MEMO_CATEGORY_CREATED", "data": { } }
```

### M-04 메모 카테고리 삭제 `DELETE /api/rooms/{roomId}/memo-categories/{categoryId}`

안의 메모도 함께 지워요. → `200 MEMO_CATEGORY_DELETED`

### M-05·M-06 메모 추가·내용 수정

- `POST /api/rooms/{roomId}/memo-categories/{categoryId}/memos` → `201 MEMO_CREATED`
- `PATCH /api/rooms/{roomId}/memos/{memoId}` → `200 MEMO_UPDATED`

```json
// M-05 Request
{ "content": "보조배터리" }   // 1~500자

// M-06 Request
{ "content": "보조배터리 2개", "version": 0 }   // version 필수: 고치기 시작할 때 M-01에서 받은 이 메모의 version

// Response, data는 M-01의 memos 항목 하나
{ "success": true, "code": "MEMO_CREATED", "data": { } }

// M-06에서 그사이 다른 멤버가 먼저 고쳤을 때
{
  "success": false,
  "code": "MEMO_VERSION_CONFLICT",
  "message": "다른 사람이 먼저 이 메모를 고쳤어요. 새 내용을 보고 다시 저장해 주세요.",
  "data": { "memoId": 12, "currentVersion": 3 }
}
```

- M-06은 보낸 `version`이 지금 버전과 다르면 덮어쓰지 않고 409예요. 프론트는 보드를 다시 불러 새 내용을 보여준 뒤, 다시 저장할 때 `currentVersion`을 보내요.

### M-07 메모 삭제 `DELETE /api/rooms/{roomId}/memos/{memoId}`

→ `200 MEMO_DELETED`

**M-01~M-07 공통 에러**

| 에러 | HTTP | code |
| --- | --- | --- |
| 이름·내용이 비었거나 길이 초과, M-06의 version 누락 | 400 | INVALID_INPUT |
| 활동 멤버가 아님 | 403 | FORBIDDEN |
| 없거나 다른 방의 카테고리 | 404 | MEMO_CATEGORY_NOT_FOUND |
| 없거나 다른 방의 메모 | 404 | MEMO_NOT_FOUND |
| 카테고리 10개 초과 | 409 | MEMO_CATEGORY_LIMIT_EXCEEDED |
| 메모 50개 초과 | 409 | MEMO_LIMIT_EXCEEDED |
| 메모 버전이 다름 (M-06, `data.memoId`, `data.currentVersion`) | 409 | MEMO_VERSION_CONFLICT |
| 조율 방 | 409 | ROOM_TYPE_NOT_SUPPORTED |

---

## 8. 일정 보드

보드는 방이 PLANNING일 때만 고칠 수 있고, 확정된 장소만 블록으로 놓아요. 편집 요청은 "내가 본 그날의 버전"을 함께 보내고, 성공하면 바뀐 날의 전체 모습과 새 버전을 돌려받아요.

### 8-1. 보드 쓰기 공통 규칙 (B-02~B-06)

| 규칙 | 내용 |
| --- | --- |
| 방 단계 | PLANNING만. 그 밖에는 `409 BOARD_LOCKED` |
| 잠금 + 버전 | 방을 잠가 동시 요청의 순서를 정하고, `dayVersion`으로 낡은 화면을 막음. 다르면 `409 SCHEDULE_VERSION_CONFLICT`(`data.dayId`, `data.currentVersion`) |
| 버전 올리기 | 실제로 바뀐 날만 `version + 1`. 제자리 이동, 같은 값으로 수정은 버전을 올리지 않음 |
| 자리 지정 | `afterItemId` = 이 블록 다음. null이면 맨 앞. 순서값은 서버가 계산 |
| 순서값 | 맨 뒤면 앞 + 1000, 사이면 가운데. 틈이 없으면 그날을 1000 간격으로 다시 매김(음수로 한 번 비켜 두고 두 단계로) |
| 하루 블록 수 | 10개까지. 넘으면 `409 DAY_ITEM_LIMIT_EXCEEDED` |
| 반영 | 변경 이력 + 커밋 후 SSE `activity` |

### B-01 보드 조회 `GET /api/rooms/{roomId}/schedule`

`date` = 시작일 + (dayIndex − 1). 블록은 순서대로, 순서값은 숨겨요.

```json
{
  "success": true,
  "code": "SCHEDULE_FETCHED",
  "data": {
    "roomStatus": "PLANNING",
    "days": [
      {
        "scheduleDayId": 3,
        "dayIndex": 1,
        "date": "2026-12-24",
        "version": 7,
        "items": [
          { "itemId": 100, "placeId": 42, "name": "광장 시장", "address": "…", "startTime": "11:00", "memo": "점심 겸 구경" }
        ]
      }
    ]
  }
}
```

### B-02 블록 추가 `POST /api/rooms/{roomId}/schedule-days/{dayId}/items`

같은 장소를 여러 블록에 놓을 수 있어요.

```json
// Request
{ "placeId": 42, "afterItemId": 100, "startTime": "14:00", "memo": "예약 필요", "dayVersion": 7 }
//  placeId 필수(확정된 장소), afterItemId null이면 맨 앞, startTime·memo 선택(memo 200자), dayVersion 필수

// Response 201
{ "success": true, "code": "SCHEDULE_ITEM_CREATED", "data": { "itemId": 101, "day": { /* B-01의 days 항목 하나 */ } } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 필수값 누락, 시각 형식 오류, memo 200자 초과 | 400 | INVALID_INPUT |
| 없거나 다른 방의 날 | 404 | SCHEDULE_DAY_NOT_FOUND |
| 없거나 다른 방의 장소 후보 | 404 | PLACE_CANDIDATE_NOT_FOUND |
| 그날의 블록이 아닌 afterItemId | 404 | SCHEDULE_ITEM_NOT_FOUND |
| 확정 안 된 장소 | 409 | PLACE_NOT_CONFIRMED |
| 보드 잠김 | 409 | BOARD_LOCKED |
| 버전 충돌 | 409 | SCHEDULE_VERSION_CONFLICT |
| 하루 10개 초과 | 409 | DAY_ITEM_LIMIT_EXCEEDED |

### B-03 블록 이동 `PATCH /api/rooms/{roomId}/schedule-items/{itemId}/position`

- `targetDayId`를 안 보내면 지금처럼 같은 날 안에서 옮겨요.
- `targetDayId`를 보내면 그날로 옮겨요. 시간과 메모는 그대로 가져가요. 이때 `targetDayVersion`도 꼭 보내요.
- `targetDayId`가 블록이 지금 있는 날이면 같은 날 이동으로 처리하고 `targetDayVersion`은 보지 않아요.
- 다른 날로 옮기면 **두 날 모두** 버전이 오르고, 변경 이력은 한 건이에요 ("1일차 광장시장: 2일차로 옮겼어요").
- 확인 순서: 떠나는 날 버전 → 옮겨 갈 날 버전 → 옮겨 갈 날 칸 수 → `afterItemId`. 그래서 다른 사람이 먼저 고쳤으면 404보다 409가 먼저 나요.

```json
// Request
{
  "afterItemId": null,      // 블록이 놓일 날에서 이 블록 다음. null이면 맨 앞
  "dayVersion": 3,          // 필수. 블록이 지금 있는 날의 version
  "targetDayId": 5,         // 선택. 옮겨 갈 날
  "targetDayVersion": 2     // targetDayId를 보내면 필수
}

// Response 200
{
  "success": true,
  "code": "SCHEDULE_ITEM_MOVED",
  "data": {
    "day": { /* 블록이 지금 놓인 날 */ },
    "fromDay": { /* 블록이 떠난 날. 다른 날로 옮겼을 때만 있음 */ }
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| dayVersion 누락, targetDayId만 있고 targetDayVersion 없음 | 400 | INVALID_INPUT |
| 없거나 다른 방의 블록 | 404 | SCHEDULE_ITEM_NOT_FOUND |
| 없거나 다른 방의 날 (targetDayId) | 404 | SCHEDULE_DAY_NOT_FOUND |
| 블록이 놓일 날의 블록이 아닌 afterItemId | 404 | SCHEDULE_ITEM_NOT_FOUND |
| 보드 잠김 | 409 | BOARD_LOCKED |
| 떠나는 날 또는 옮겨 갈 날의 버전 충돌 | 409 | SCHEDULE_VERSION_CONFLICT |
| 옮겨 갈 날이 10개로 참 | 409 | DAY_ITEM_LIMIT_EXCEEDED |

### B-04 블록 수정 `PATCH /api/rooms/{roomId}/schedule-items/{itemId}`

- `startTime`과 `memo`는 항상 둘 다 보내요(최종값). null이면 비워요.
- 시간이 앞·뒤 블록과 어긋나도 막지 않고 `warnings`로 알려줘요. 경고가 없으면 `warnings` 필드가 빠져요.

```json
// Request
{ "startTime": "15:00", "memo": "시간 변경", "dayVersion": 8 }

// Response 200
{ "success": true, "code": "SCHEDULE_ITEM_UPDATED", "data": { "day": { }, "warnings": ["TIME_ORDER_MISMATCH"] } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| dayVersion 누락, 시각 형식 오류, memo 200자 초과 | 400 | INVALID_INPUT |
| 없거나 다른 방의 블록 | 404 | SCHEDULE_ITEM_NOT_FOUND |
| 보드 잠김 | 409 | BOARD_LOCKED |
| 버전 충돌 | 409 | SCHEDULE_VERSION_CONFLICT |

### B-05 블록 삭제 `DELETE /api/rooms/{roomId}/schedule-items/{itemId}?dayVersion=8`

```json
{ "success": true, "code": "SCHEDULE_ITEM_DELETED", "data": { "day": { /* 바뀐 날 */ } } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| dayVersion 누락 | 400 | INVALID_INPUT |
| 없거나 다른 방의 블록 | 404 | SCHEDULE_ITEM_NOT_FOUND |
| 보드 잠김 | 409 | BOARD_LOCKED |
| 버전 충돌 | 409 | SCHEDULE_VERSION_CONFLICT |

### B-06 두 날 맞바꾸기 `PATCH /api/rooms/{roomId}/schedule-days/{dayId}/position`

- 경로의 날과 `otherDayId`의 날의 일정을 통째로 맞바꿔요.
- 블록은 건드리지 않고 두 날의 일차(`day_index`)만 바꿔요. 날짜는 일차로 계산하고 블록은 날에 달려 있어서, 블록의 시간·메모·순서가 그대로 따라가요. 두 날이 모두 10칸이어도 돼요.
- `(plan_room_id, day_index)`가 UNIQUE라서 한쪽을 0으로 비켜 두고 단계마다 flush해요.
- 두 날 모두 버전이 오르고, 변경 이력은 방 단위(`PLAN_ROOM`)로 한 건이에요 ("1일차와 2일차 일정을 서로 바꿨어요").

```json
// Request
{ "dayVersion": 4, "otherDayId": 6, "otherDayVersion": 2 }   // 셋 다 필수

// Response 200, 바뀐 두 날을 일차 순서로
{ "success": true, "code": "SCHEDULE_DAYS_SWAPPED", "data": { "days": [ { }, { } ] } }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| 값 누락, 같은 날끼리 | 400 | INVALID_INPUT |
| 없거나 다른 방의 날 | 404 | SCHEDULE_DAY_NOT_FOUND |
| 보드 잠김 | 409 | BOARD_LOCKED |
| 두 날 중 하나라도 버전 충돌 | 409 | SCHEDULE_VERSION_CONFLICT |

---

## 9. 실시간 동기화 (SSE)

SSE는 "무엇이 바뀌었다"를 알리는 통로이고, 정확한 현재 상태는 항상 REST 조회가 기준이에요. 세션 쿠키 덕분에 브라우저 기본 `EventSource`로 연결돼요.

### E-01 이벤트 구독 `GET /api/rooms/{roomId}/events`

- 연결: `new EventSource(url, { withCredentials: true })`. 활동 멤버가 아니면 스트림을 열기 전에 403/404
- 연결 직후 `connected`, 25초마다 `: ping` 주석, 30분 후 끊김(브라우저가 자동 재연결)
- 멤버당 연결 3개까지. 넘으면 **가장 오래된 연결**에 `stream.replaced`를 보내고 닫아요.
- 방을 나가거나 로그아웃하면 서버가 연결을 닫아요.
- 서버 한 대 전제예요. 연결 목록이 서버 메모리에 있어서, 서버를 늘리면 서버 사이에 소식을 전하는 장치가 필요해요.

### 9-1. 이벤트 종류

| 종류 | 이벤트 이름 | DB 기록 | SSE `id` | 재연결 때 다시 받음 | data |
| --- | --- | --- | --- | --- | --- |
| 연결 | `connected` | - | 없음 | - | `{ "latestEventId": 1531 }` |
| 영속 | `activity` | 남김 | 기록 id | 받음 | H-01의 이력 항목 하나 |
| 일시 | `survey.submitted` | 안 남김 | 없음 | 안 받음 | `{ "memberId": 11 }` 설문을 낸 멤버 |
| 일시 | `vote.updated` | 안 남김 | 없음 | 안 받음 | 바뀐 안건 |
| 일시 | `place.agreement_changed` | 안 남김 | 없음 | 안 받음 | 반응이 바뀐 장소 |
| 일시 | `comment.created` | 안 남김 | 없음 | 안 받음 | 코멘트와 대상 id |
| 일시 | `room.status_changed` | 안 남김 | 없음 | 안 받음 | 방 상태 |
| 일시 | `member.left` | 안 남김 (퇴장 자체는 `activity`로도 감) | 없음 | 안 받음 | 나간 멤버 |
| 제어 | `resync.required` | - | 없음 | - | `{ "latestActivityId": … }` |
| 제어 | `stream.replaced` | - | 없음 | - | 없음 |

- `activity`로 가는 것: 멤버 합류·퇴장, 설문 마감, 조율 완료, 안건 열림·결정·미결, 장소 등록·칸 변경·확정·삭제·기한 만료 미응답 처리, 일정 변경, 계획 확정, 메모 보드 변경
- 일시 이벤트는 금방 다시 바뀌는 숫자예요. 놓쳤으면 프론트가 그 화면을 다시 조회하면 돼요.
- 프론트는 일시 이벤트나 `activity`를 받으면 관련 화면 데이터를 다시 불러요. `activity`의 `entityType`이 `MEMBER`면 화면 전체를 다시 불러요.

```
event: connected
data: {"latestEventId":1531}

id: 1532
event: activity
data: {"logId":1532,"actor":{"memberId":10,"name":"민수"},"entityType":"SCHEDULE_ITEM","entityId":100,"action":"UPDATE","summary":"1일차 광장시장: 11:00 → 15:00","createdAt":"2026-11-13T10:00:00"}

: ping
```

### 9-2. 재연결

1. 브라우저가 `Last-Event-ID`를 보내며 재연결
2. 서버는 연결을 먼저 등록하고(그 사이 생긴 `activity`는 버퍼에 모음), 이 방의 기록 중 `id > Last-Event-ID`를 순서대로 보낸 뒤, 버퍼에서 마지막으로 보낸 id보다 큰 것만 이어서 보내요.
3. 놓친 기록이 200개를 넘거나, 클라이언트가 보낸 id가 서버 최신 id보다 크면 `resync.required` → 클라이언트는 화면을 처음부터 다시 조회
4. 일시 이벤트는 다시 보내지 않으므로, 보고 있던 화면은 재연결 후 다시 조회

### 9-3. 서버 구현 원칙

- `@TransactionalEventListener(AFTER_COMMIT)`에서 전송. 롤백된 변경은 알리지 않고, 프론트가 다시 조회할 때 커밋된 값을 읽게 해요.
- 변경 이력을 남기는 메서드는 `Propagation.MANDATORY`라서 상태를 바꾼 트랜잭션 안에서 함께 저장돼요.

---

## 10. 변경 이력·비접속 요약

### 10-1. 기록하는 변경

| 일어난 일 | entity_type | 요약 예시 |
| --- | --- | --- |
| 멤버 합류 / 나감 | MEMBER | 서연님이 합류했어요 |
| 설문 마감, 조율 완료 | PLAN_ROOM | 설문이 마감됐어요 |
| 안건 열림 / 결정 / 미결 | AGENDA | 숙소는 호텔로 결정됐어요 |
| 장소 등록 / 삭제 / 칸 변경 / 확정 | PLACE_CANDIDATE | 해운대 시장이 확정됐어요 |
| 장소 투표 기한 만료 미응답 처리 (스케줄러) | PLACE_CANDIDATE | 해운대 시장: 응답 기한이 지나 미응답 처리됐어요 |
| 블록 추가 / 수정·이동 / 삭제 | SCHEDULE_ITEM | 1일차 해운대 시장: 11:00 → 15:00 |
| 두 날 맞바꾸기 | PLAN_ROOM | 1일차와 2일차 일정을 서로 바꿨어요 |
| 최종 확정 | PLAN_ROOM | 최종 계획이 확정됐어요 |
| 메모 카테고리 / 메모 추가·수정·삭제 (자유 방) | MEMO_CATEGORY / MEMO | 준비물: 메모가 추가됐어요 (메모 내용은 넣지 않음) |

- 표, 반응 하나하나, 코멘트, 예산 선지 추가·삭제는 기록하지 않아요. 장소는 **칸이 바뀔 때만** 기록해요.
- 스케줄러가 한 변경은 행위자가 null이고, 화면에는 "시스템"으로 보여요.
- 요약 문구는 기록할 때 만들어 저장해요. 나중에 장소가 지워져도 그때 문구가 남아야 해서예요.

### H-01 변경 이력 `GET /api/rooms/{roomId}/change-logs?cursor=&size=20`

- 커서 방식: `cursor`보다 작은 id를 최신순으로 `size`(1~100, 기본 20)개. `nextCursor`가 null이면 끝
- 인덱스 `(plan_room_id, id)`

```json
{
  "success": true,
  "code": "CHANGE_LOGS_FETCHED",
  "data": {
    "items": [
      {
        "logId": 1532,
        "actor": { "memberId": 10, "name": "민수" },   // null이면 시스템
        "entityType": "SCHEDULE_ITEM",
        "entityId": 100,
        "action": "UPDATE",                             // CREATE / UPDATE / DELETE
        "summary": "1일차 해운대 시장: 11:00 → 15:00",
        "createdAt": "2026-11-13T10:00:00"
      }
    ],
    "nextCursor": 1500
  }
}
```

| 에러 | HTTP | code |
| --- | --- | --- |
| size가 1~100이 아님 | 400 | INVALID_INPUT |

### H-02 비접속 요약 `GET /api/rooms/{roomId}/summary`

- 기준: `last_seen_at` 이후, **내가 한 변경은 제외**. 비어 있으면 합류 시각부터
- 같은 종류는 묶고 그룹마다 최대 5줄. 일정 변경은 변경이 기록된 **날짜별 건수**로 줄여요("2026-12-01 일정 3건 변경", 여행 일차 기준 아님)
- 장소 등록은 그 사이 지워진 장소를 빼요.
- `needsMyAction`: 내가 할 일(미제출 설문, 아직 투표 안 한 안건)
- 조회만으로는 `last_seen_at`을 바꾸지 않아요.

```json
{
  "success": true,
  "code": "ROOM_SUMMARY_FETCHED",
  "data": {
    "since": "2026-11-12T13:00:00",
    "until": "2026-11-13T10:00:00",
    "totalChanges": 6,
    "groups": [
      { "kind": "PLACE_REGISTERED", "count": 3, "lines": ["해운대 시장", "해동용궁사", "흰여울 문화마을"] },
      { "kind": "AGENDA_RESOLVED", "count": 1, "lines": ["숙소는 호텔로 결정됐어요"] }
    ],
    "needsMyAction": {
      "surveyNotSubmitted": false,
      "unvotedAgendas": [ { "agendaId": 33, "title": "예산을 정해주세요", "deadlineAt": "2026-11-15T12:00:00" } ]
    }
  }
}
```

`kind`: `MEMBER_JOINED`, `MEMBER_LEFT`, `SURVEY_CLOSED`, `COORDINATION_COMPLETED`, `AGENDA_OPENED`, `AGENDA_RESOLVED`, `AGENDA_EXPIRED`, `PLACE_REGISTERED`, `PLACE_DELETED`, `PLACE_STAGE_CHANGED`, `PLACE_CONFIRMED`, `PLACE_DEADLINE_PROCESSED`, `SCHEDULE_CHANGED`, `PLAN_FINALIZED`, `MEMO_BOARD_CHANGED`

### H-03 마지막 확인 시각 갱신 `POST /api/rooms/{roomId}/seen`

- `last_seen_at = max(현재 값, seenUntil)`. 서버 시각으로 갱신하지 않아요. H-02를 받은 뒤 생긴 변경을 본 것으로 처리해 영원히 놓치는 일을 막으려고요.
- 방을 잠그지 않아요.

```json
// Request
{ "seenUntil": "2026-11-13T10:00:00" }   // H-02의 until

// Response 200
{ "success": true, "code": "ROOM_SEEN_UPDATED", "message": "확인 시각을 갱신했습니다." }
```

| 에러 | HTTP | code |
| --- | --- | --- |
| seenUntil 누락, 시각 형식 오류 | 400 | INVALID_INPUT |

---

## 11. 스케줄러

모두 대상마다 **별도 트랜잭션**에서 방 행을 잠근 뒤 조건을 다시 확인해요. 사용자 요청과 겹쳐도 결과는 한 번만 반영되고, 한 방에서 실패해도 다른 방은 처리돼요.

| 작업 | 주기 | 대상 | 처리 |
| --- | --- | --- | --- |
| 설문 마감 | 매분 (1번째) | SURVEYING이고 의견 마감이 지난 방 (`D-DAY` 전) | 제출 1건 이상이면 마감(5-1), 0건이면 방 `EXPIRED` |
| 안건 마감 | 매분 (2번째) | 마감이 지난 VOTING 안건이 있는 방 | 미결(`EXPIRED`). 최종 확정이면 방 PLANNING. 설문 안건·최종 확정은 `D-DAY`부터 대상에서 빠지고 자유 안건은 그 뒤에도 대상 |
| `D-DAY` 최종 집계 | 매분 (3번째) | 출발일 00:00이 된 조율 방 (SURVEYING·PLANNING·REVIEWING) | 맨 앞 "기한과 진행 규칙" 4번. 집계 뒤 `FINALIZED`가 아니면 방 `EXPIRED` |
| 장소 투표 기한 | 매분 | 기한이 지난 미확정·미처리 후보가 있는 조율 PLANNING 방 | 반응하지 않은 남은 멤버에게 `ABSTAIN`, `deadlineProcessedAt` 기록 (7-3) |
| 방 삭제 | 매일 03:00 | 아래 조건 | 방과 모든 하위 데이터 삭제 |

### 11-1. 방 삭제 조건

방 상태(`EXPIRED` 여부)와 상관없이 아래 중 하나면 지워요.

| 조건 | 결정 |
| --- | --- |
| 설문 응답이 0건이고 의견 마감 + 7일이 지남 | 아무도 참여하지 않으면 일주일 뒤 삭제. 의견 마감이 없는 자유 방은 해당 없음 |
| 종료일 + 14일이 지남 | 여행이 끝나고 2주 뒤 자동 삭제 (모든 방) |

**삭제 순서** (외래 키 때문에 자식부터, 방 하나당 한 트랜잭션)

1. comment, vote, place_reaction, schedule_item
2. `agenda_item.resolved_option_id = NULL` (안건과 선지가 서로를 가리켜서 먼저 끊음)
3. agenda_option, agenda_item, schedule_day, place_candidate, survey_response, change_log
4. memo_item, memo_category (멤버를 가리켜서 멤버보다 먼저)
5. plan_room_member, plan_room

---

## 12. 동시성·정합성 종합

### 12-1. 상태의 원천

| 알고 싶은 것 | 기준 | 저장 여부 |
| --- | --- | --- |
| 설문 항목의 최종값 | 항목별 가장 최근 회차 안건의 `resolved_option_id` | 저장 |
| 장소 칸 | WANT 수 vs 남은 멤버 수, `confirmed_at` | 계산 (확정만 저장) |
| 장소 종류 | `placeType` → 분류표 | 계산 |
| 보드 편집 가능 여부 | `plan_room.status = PLANNING` | 저장 |
| 최종 확정 여부 | `plan_room.status = FINALIZED` | 저장. 최종 확정 안건 결정과 같은 트랜잭션 |
| 투표 자격자 수 | `agenda_item.total_voter` | 저장. 자격자 퇴장 시 같은 트랜잭션에서 −1 |
| 날짜 | 시작일 + (`day_index` − 1) | 계산 |

### 12-2. 충돌 시나리오

| # | 동시에 일어나는 일 | 막지 않으면 | 처리 |
| --- | --- | --- | --- |
| 1 | 마지막 표 + 마감 스케줄러 | 결과가 두 번 반영 | 방 잠금 후 안건을 다시 읽어 "아직 VOTING인가" 확인 |
| 2 | 마지막 동의 표 + 퇴장 | 판정 누락·중복 | 둘 다 방 잠금 안에서 같은 판정 |
| 3 | 장소 확정 + 새 멤버 합류 | 새 멤버 반응 없이 확정 | P-06이 잠금 안에서 다시 셈 |
| 4 | 최종 확정 요청 + 블록 편집 | 바뀐 보드를 못 본 채 투표 | 편집이 먼저면 바뀐 보드로 잠김, 요청이 먼저면 편집이 `BOARD_LOCKED` |
| 5 | 같은 장소 동시 등록 | 후보 중복 | 방 잠금 + 유니크, 늦은 쪽 409 |
| 6 | 다음 회차 동시 요청 | 같은 회차 두 개 | 방 잠금 + `UNIQUE(plan_room_id, subject, title, round)` |
| 7 | 후보 한도 직전 동시 등록 | 한도 초과 | 방 잠금 안에서 개수 확인 |
| 8 | 장소 삭제 + 그 장소 코멘트 작성 | 지워진 후보에 코멘트 | 삭제가 후보 행을 잠금. 그래도 겹치면 404 |
| 9 | 잠금 대기 중 마감 시각 지남 | 마감된 안건에 표 | 잠금을 잡은 뒤 현재 시각을 구함 |

---

## 13. 아직 정할 것

코드에도 아직 정해지지 않은 것이에요.

- [ ] **정원 10명 고정**: `max_capacity` 컬럼은 있지만 방을 만들 때 바꿀 수 없어요(항상 10). 방마다 정할 수 있게 할지 정해야 해요.
- [ ] **`avoidNote` 필수 여부**: 지금은 필수(`@NotBlank`)예요. 화면 문구("없어도 돼요" 등)와 맞는지 확인이 필요해요.
- [ ] **`NOT_PLACE_OWNER` 에러 코드**: "등록한 사람만 삭제"용 코드가 남아 있지만 쓰이지 않아요. 삭제 권한은 "누구나"로 정했으니 코드를 지울지 정해야 해요.
- [ ] **나가기 멱등성**: 나간 멤버가 R-06을 다시 부르면 멤버 검사에서 `403 FORBIDDEN`일 수 있어요. "이미 나갔으면 같은 성공"으로 할지 확인이 필요해요.
- [ ] **혼자인 방**: 혼자 설문을 내면 바로 마감돼 나중에 들어온 친구는 예산·숙소·이동 강도를 낼 수 없어요. 지금은 제출 전 확인창으로 알리고 "친구 먼저 초대하기" 버튼을 둬요. 서버 규칙을 바꿀지는 아직 정하지 않았어요.

**정해진 규칙**

- 혼자라도 설문은 해야 해요.
- 장소 확정은 취소할 수 없고, 후보 삭제는 누구나 할 수 있어요.
- 최종 확정 뒤에는 코멘트를 달 수 없어요.
- 설문 마감 전에는 다른 멤버의 응답 내용을 공개하지 않아요.
- 최종 투표를 연 사람은 동의한 것으로 들어가요.
