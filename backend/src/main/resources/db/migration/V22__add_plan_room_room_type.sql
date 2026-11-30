-- 방 종류 (ADR 0002). 조율 방은 COORDINATED, 자유 방은 FREE다. 방을 만든 뒤에는 바꾸지 않는다
-- 기존 방은 모두 조율 방이 된다
ALTER TABLE plan_room
    ADD COLUMN room_type VARCHAR(20) NOT NULL DEFAULT 'COORDINATED';
