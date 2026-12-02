-- 메모의 버전. 처음 0이고 내용이 바뀔 때마다 1씩 오른다 (일정의 schedule_day.version과 같은 방식)
-- 수정 요청의 version과 비교해, 두 사람이 같은 메모를 고칠 때 나중 사람이 앞사람 글을 모르고 덮어쓰지 않게 한다
-- 기존 메모는 모두 0에서 시작한다
ALTER TABLE memo_item
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
