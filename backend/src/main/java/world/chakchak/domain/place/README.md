# place — 장소 검색과 후보 보드

Google Places로 장소를 검색하고, 방에 후보로 올리고, 멤버들이 "가고 싶어요"와 "별로예요"로 반응하게 한다. 후보는 반응 수에 따라 칸반 보드의 칸으로 나뉜다. 조율 방 후보에는 출발일까지 남은 시간에 따른 동적 투표 기한이 붙고, 기한 전에는 전원 동의, 기한이 지나 미응답(`ABSTAIN`) 처리된 뒤에는 최소 응답자 수(2명, 1인 방은 1명) 이상이 응답하고 미응답을 제외한 실제 응답자 과반수 초과일 때 확정할 수 있다. 확정된 장소만 일정에 놓을 수 있다. 조율 방이 아닌 방(자유 방)에서는 올리는 순간 확정된다(ADR 0002).

## API

| 메서드 | 경로 | 하는 일 |
| --- | --- | --- |
| GET | `/api/rooms/{roomId}/places/search` | 장소 검색 (여행지를 검색어 앞에 붙인다) |
| POST | `/api/rooms/{roomId}/place-candidates` | 후보 등록 (등록한 사람의 "가고 싶어요"가 함께 남는다). 사용자별 1분 30회 |
| GET | `/api/rooms/{roomId}/place-candidates` | 칸반 보드 |
| GET | `/api/rooms/{roomId}/place-candidates/{placeId}` | 후보 상세와 멤버별 반응 |
| PUT | `/api/rooms/{roomId}/place-candidates/{placeId}/reaction` | 반응 정하기·바꾸기 |
| DELETE | `/api/rooms/{roomId}/place-candidates/{placeId}/reaction` | 반응 지우기 |
| POST | `/api/rooms/{roomId}/place-candidates/{placeId}/confirm` | 확정 |
| DELETE | `/api/rooms/{roomId}/place-candidates/{placeId}` | 후보 삭제 (조율 방은 확정 전만, 그 밖의 방은 일정에 없는 곳만) |
| GET | `/api/rooms/{roomId}/place-candidates/{placeId}/comments` | 장소 코멘트 목록 |
| POST | `/api/rooms/{roomId}/place-candidates/{placeId}/comments` | 장소 코멘트 작성 |

## 주요 클래스

| 클래스 | 하는 일 |
| --- | --- |
| [`PlaceCandidate`](entity/PlaceCandidate.java) | 방에 올라온 후보. `confirmedAt`이 있으면 확정된 장소, `votingDeadlineAt` / `deadlineProcessedAt`으로 투표 기한과 미응답 처리를 관리한다 |
| [`PlaceReaction`](entity/PlaceReaction.java) | 멤버 한 명의 반응(`WANT`, `NOPE`, 기한 만료 시 시스템 부여 `ABSTAIN`). 멤버당 후보 하나에 1개 |
| [`PlaceStage`](dto/PlaceStage.java) | 칸 계산. DB에 저장하지 않는다 |
| [`PlaceCandidateService`](service/PlaceCandidateService.java) | 등록, 보드, 반응, 확정, 삭제, 코멘트 |
| [`PlaceDeadlineService`](service/PlaceDeadlineService.java) | 투표 기한이 지난 후보의 미응답 활동 멤버에게 `ABSTAIN`을 부여하고 `deadlineProcessedAt`과 활동 기록을 남긴다. 최종 확정 투표(`REVIEWING`)에서 `PLANNING`으로 돌아올 때 미확정·미처리 후보의 기한을 `REVIEWING`에 머문 시간만큼(출발 시각 제한) 연장한다 |
| [`PlaceDeadlineScheduler`](scheduler/PlaceDeadlineScheduler.java) | 매분 기한이 지난 후보가 있는 방을 찾아 방별 트랜잭션으로 `PlaceDeadlineService`를 실행한다 |
| [`PlaceSearchService`](service/PlaceSearchService.java) | 검색 |
| [`PlaceSearchClient`](service/PlaceSearchClient.java) | 외부 검색 창구 인터페이스. 구현은 [`infra/google`](../../infra/README.md)에 있다 |
| [`ActivePlaceFilter`](service/ActivePlaceFilter.java) | room의 비접속 요약에서 그 사이 지워진 장소를 빼 준다 |

## 알아 둘 규칙과 설계

### 등록은 Google 호출을 트랜잭션 밖으로 뺀다

`register`에는 `@Transactional`을 붙이지 않았다. Google 상세 조회를 트랜잭션 안에 넣으면, 외부 API를 기다리는 동안(최대 3초) DB 연결과 방 잠금을 붙잡게 된다. 그래서 세 단계로 나눈다.

1. 짧은 읽기 트랜잭션에서 활동 멤버인지, 방이 `PLANNING`인지 확인한다. Google은 유료라서, 방 멤버가 아닌 사람이 호출을 일으키지 못하게 먼저 막는다.
2. 트랜잭션 밖에서 Google 상세를 조회한다.
3. `TransactionTemplate` 안에서 방을 잠그고, 멤버와 상태, 한도(여행 일수 × 10), 중복을 다시 확인한 뒤 저장한다. Google을 기다리는 사이 상태가 바뀌었을 수 있기 때문이다.

검색(`PlaceSearchService`)도 같은 이유로 트랜잭션을 걸지 않는다. 올리기와 검색에는 모두 사용자별 1분 30회 제한(`@RateLimit`)이 있다. 둘 다 Google을 부르기 때문이다.

### 조율 방이 아닌 방은 올리면 바로 확정이다

조율 방이 아닌 방에는 전원 동의 절차가 없다. 3단계의 저장과 같은 트랜잭션에서 `candidate.confirm(clock)`을 불러, 응답의 칸이 `CONFIRMED`이고 `confirmedAt`이 있다. 올린 사람의 "가고 싶어요"는 그대로 남긴다. 반응과 확정 API는 고치지 않았다. 모든 장소가 이미 확정이라, 반응 API는 기존 규칙(`PLACE_ALREADY_CONFIRMED`)으로 막히고 확정 API는 이미 확정된 장소에 아무것도 바꾸지 않고 같은 응답(200)을 돌려준다.

### 칸은 저장하지 않고 매번 계산한다

칸은 네 가지다. 확정됐으면 `CONFIRMED`다. 남아 있는 멤버 전원이 가고 싶다고 했으면 `FULL`, 2명 이상이면 `PARTIAL`, 그 밖에는 `COMPLEMENT`다. 멤버가 들어오거나 나가면 같은 후보라도 칸이 바뀌므로 저장해 둘 수 없다. 반응이 바뀔 때마다 실시간 소식(`place.agreement_changed`)을 보내고, 칸까지 바뀐 경우에만 활동 기록(`PLACE_STAGE_CHANGED`)을 남긴다. 같은 버튼을 다시 누르면 아무것도 남기지 않는다.

### 동적 투표 기한과 미응답(`ABSTAIN`) 처리

조율 방에서 후보를 등록하면 출발 시각(여행 시작일 00:00)까지 남은 시간의 1/3을 `[6시간, 7일]` 범위로 고정해 `votingDeadlineAt`을 정하고, 출발 시각을 넘지 않게 자른다. 자유 방은 즉시 확정되므로 기한을 두지 않는다(`null`).

최종 확정 투표(`REVIEWING`) 중에는 장소 반응과 확정이 막혀 있으므로, 반대 표나 미결 마감 등으로 방이 `PLANNING`으로 돌아올 때 같은 방 잠금 트랜잭션 안에서 `PlaceDeadlineService.extendDeadlinesForReviewing`을 호출한다. `FINAL_PLAN` 안건의 `createdAt`부터 복귀 시각(`now`)까지의 기간만큼 미확정·미처리 후보의 `votingDeadlineAt`을 뒤로 미뤄(출발 시각을 넘지 않게 제한, 기존 기한보다 줄이지 않음) 후보별 남은 응답 시간을 보존한다. 이미 확정됐거나 미응답 처리된 후보는 건드리지 않는다.

`PlaceDeadlineScheduler`는 매분 기한이 지난 미확정·미처리 후보가 있는 조율 `PLANNING` 방을 찾아, 방마다 별도 트랜잭션으로 `PlaceDeadlineService.processRoomDeadlines`를 호출한다. 방 잠금을 먼저 잡고 상태와 대상 후보를 다시 확인한 뒤, 아직 반응하지 않은 활동 멤버에게 `ABSTAIN`을 부여하고 `deadlineProcessedAt`과 시스템 활동 기록(`PLACE_DEADLINE_PROCESSED`)을 남긴다. 자동 확정은 하지 않는다. 사용자가 `PUT /reaction`으로 `ABSTAIN`을 직접 보낼 수는 없으며(`INVALID_PLACE_REACTION`), 기한 처리 후에도 `ABSTAIN` 상태의 멤버가 뒤늦게 `WANT`나 `NOPE`로 응답하거나 반응을 취소할 수 있다.

### 확정은 잠근 뒤 다시 센다

화면에서는 확정 가능해 보였어도, 그 사이 누가 들어오거나 반응을 바꿨을 수 있다. 그래서 `confirm`은 방을 잠근 뒤 인원과 반응을 다시 센다.

- 미응답 처리 전(`deadlineProcessedAt == null`): 활동 멤버 전원이 `WANT`여야 확정되며, 부족하면 `409 NOT_FULLY_AGREED`를 돌려준다.
- 미응답 처리 후(`deadlineProcessedAt != null`): `ABSTAIN`과 미응답 후발 참여자를 제외한 실제 응답자(`WANT + NOPE`)가 최소 2명(1인 방은 예외로 1명, `min(2, activeMemberCount)`) 이상이면서 응답자의 과반수 초과(`WANT * 2 > WANT + NOPE`)일 때 확정된다. 최소 응답자 수 미만이면 `409 INSUFFICIENT_RESPONDERS`, 최소 응답자 수는 넘겼지만 과반수 미만·동점이면 `409 MAJORITY_NOT_REACHED`를 돌려준다(둘 다 `wantCount`, `respondedCount`, `minResponders`를 data로 내려준다).

이미 확정된 후보면 같은 응답을 돌려줘서, 두 사람이 거의 동시에 눌러도 기록은 한 번만 남는다.

### 삭제와 코멘트가 겹치는 경우

조율 방에서 확정된 장소는 일정 블록이 가리킬 수 있으므로 지우지 않는다. 조율 방이 아닌 방은 모든 장소가 확정이라 확정된 장소도 지울 수 있고, 대신 일정 블록이 가리키는지를 `ScheduleDayService.isPlaceInSchedule`로 직접 봐서 가리키면 `PLACE_IN_SCHEDULE`로 막는다. 일정 쓰기도 방을 잠그므로 확인한 뒤에 블록이 생기지 않는다. 확정 전 후보는 행을 완전히 지우기 때문에, 같은 장소를 다시 올리면 새 id가 생긴다. 코멘트 작성은 방을 잠그지 않는다. 대신 삭제할 때 후보 행을 `findByIdForUpdate`로 잠가서, 저장 중인 코멘트가 끝날 때까지 기다리게 한다. 그래도 삭제 직후 코멘트가 저장되려 하면 외래 키에 걸린다. `PlaceCandidateService.addComment`가 이때의 `DataIntegrityViolationException`을 500 대신 `PLACE_CANDIDATE_NOT_FOUND`로 바꿔 돌려준다.

## 다른 패키지와의 관계

place는 room의 잠금과 인원 세기를 쓰고, 코멘트 저장은 comment에 맡긴다. schedule은 확정된 장소만 블록으로 놓는다. room의 나가기는 `deleteReactionsByMember`로 나간 사람의 반응을 지운다. Google 호출은 `PlaceSearchClient` 인터페이스만 알고, 실제 HTTP는 infra가 맡는다. 그래서 service 테스트에서는 Google 없이 가짜 구현을 넣을 수 있다.
