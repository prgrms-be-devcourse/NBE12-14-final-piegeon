-- 미응답 처리 스케줄러가 기한이 지난 미확정·미처리 후보를 빠르게 찾기 위한 인덱스
ALTER TABLE place_candidate
    ADD KEY idx_place_candidate_deadline (confirmed_at, deadline_processed_at, voting_deadline_at);
