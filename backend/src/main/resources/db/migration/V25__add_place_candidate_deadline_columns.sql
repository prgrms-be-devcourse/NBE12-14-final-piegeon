-- 조율 방 장소 후보의 투표 마감 시각과 미응답 처리 완료 시각. 자유 방은 NULL이다.
ALTER TABLE place_candidate
    ADD COLUMN voting_deadline_at    DATETIME(6) AFTER confirmed_at,
    ADD COLUMN deadline_processed_at DATETIME(6) AFTER voting_deadline_at;
