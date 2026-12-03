# memo — 메모 보드

조율 방이 아닌 방(자유 방)에서 설문과 안건 대신 쓰는 메모 보드를 맡는다. 메모 보드는 방마다 하나이고, 멤버가 만든 메모 카테고리와 그 안의 메모로 이루어진다(ADR 0002). 조율 방에서는 모든 API가 `409 ROOM_TYPE_NOT_SUPPORTED`다.

## API

| 메서드 | 경로 | 성공 코드 | 하는 일 |
| --- | --- | --- | --- |
| GET | `/api/rooms/{roomId}/memo-board` | `MEMO_BOARD_FETCHED` | 메모 카테고리와 그 안의 메모, 순서대로 |
| POST | `/api/rooms/{roomId}/memo-categories` | `MEMO_CATEGORY_CREATED` (201) | 메모 카테고리 추가 (맨 뒤) |
| PATCH | `/api/rooms/{roomId}/memo-categories/{categoryId}` | `MEMO_CATEGORY_UPDATED` | 이름 수정 |
| DELETE | `/api/rooms/{roomId}/memo-categories/{categoryId}` | `MEMO_CATEGORY_DELETED` | 삭제. 안의 메모도 함께 지운다 |
| POST | `/api/rooms/{roomId}/memo-categories/{categoryId}/memos` | `MEMO_CREATED` (201) | 메모 추가 (맨 뒤) |
| PATCH | `/api/rooms/{roomId}/memos/{memoId}` | `MEMO_UPDATED` | 내용 수정. 보드에서 받은 `version`을 함께 보낸다 |
| DELETE | `/api/rooms/{roomId}/memos/{memoId}` | `MEMO_DELETED` | 삭제 |

에러: 활동 멤버가 아니면 `403 FORBIDDEN`, 없거나 다른 방의 것이면 `404 MEMO_CATEGORY_NOT_FOUND`·`404 MEMO_NOT_FOUND`, 방마다 메모 카테고리 10개·메모 카테고리마다 메모 50개를 넘으면 `409 MEMO_CATEGORY_LIMIT_EXCEEDED`·`409 MEMO_LIMIT_EXCEEDED`, 메모를 고치는 사이 다른 멤버가 먼저 고쳤으면 `409 MEMO_VERSION_CONFLICT`. 이름은 30자, 내용은 500자까지이고 앞뒤 공백을 지운 뒤 비면 `400 INVALID_INPUT`이다.

## 주요 클래스

| 클래스 | 하는 일 |
| --- | --- |
| [`MemoCategory`](entity/MemoCategory.java) | 메모 카테고리 (`memo_category`, V23). 이름 규칙을 지킨다 |
| [`MemoItem`](entity/MemoItem.java) | 메모 (`memo_item`, V24·V28). 내용 규칙을 지키고 `version`을 가진다 |
| [`MemoBoardService`](service/MemoBoardService.java) | 보드 조회와 메모 카테고리·메모의 추가·수정·삭제 |

## 알아 둘 규칙과 설계

### 쓰기는 방을 잠근 뒤 순서값을 계산한다

쓰기는 일정 보드처럼 `roomService.getForUpdate` → `roomMemberService.getActiveMember` → 방 종류 확인 순서로 시작한다. 새 순서값은 같은 부모의 마지막 순서값 + 1000(처음이면 1000)이다. 같은 방의 쓰기가 방 잠금으로 한 줄로 서므로, 동시에 추가해도 순서값이 겹치지 않는다. 순서값은 응답에 내보내지 않고 목록 안의 순서로만 보여 준다. 끌어서 순서 바꾸기는 아직 없지만 컬럼은 준비해 두었다.

### 누구나 고치고 지운다

같은 방의 활동 멤버면 다른 멤버가 만든 메모 카테고리와 메모도 고치고 지울 수 있다. 만든 사람이 방을 나가도 보드를 정리할 수 있게 하기 위해서다. 나간 멤버의 이름은 그대로 보인다.

### 메모 수정은 버전으로 덮어쓰기를 막는다

방 잠금은 서버에 동시에 도착한 요청의 순서만 정한다. A가 메모를 고치는 사이 B가 먼저 저장하면, 잠금만으로는 A가 B의 글을 모르고 덮어쓰는 것을 막지 못한다. 그래서 일정 보드의 `ScheduleDay.version`처럼 `MemoItem.version`을 두고, 수정 요청의 `version`(고치기 시작할 때 본 버전)과 비교한다. 다르면 `MEMO_VERSION_CONFLICT`와 함께 지금 버전을 돌려주고, 프론트는 쓰던 글을 남긴 채 새 내용을 보여 준다. 같은 내용으로 저장하면 버전을 올리지 않는다. 메모 카테고리 이름에는 아직 버전이 없다.

### 쓰기마다 방 활동 내역에 한 건

`ChangeLogService.record`로 `MEMO_BOARD_CHANGED`를 남긴다. 대상 종류는 메모 카테고리면 `MEMO_CATEGORY`, 메모면 `MEMO`다. 기록이 남으면 커밋 뒤 `activity`로 방 전원에게 가서 다른 멤버 화면이 따라 바뀐다(ADR 0001).

### 지우는 순서

메모가 메모 카테고리를 가리키므로 메모 카테고리를 지울 때는 그 안의 메모부터 지운다. 방 정리(`RoomCleanupService`)도 `memo_item`, `memo_category`를 방 멤버보다 먼저 지운다.
