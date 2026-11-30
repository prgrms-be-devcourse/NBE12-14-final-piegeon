-- One-time seed for the isolated chakchak_perf_test schema.
-- Run signup.sh first so bench-vu-01..30 and bench-writer exist.
-- This script never deletes data. It aborts if a benchmark room already exists.

DELIMITER $$
CREATE PROCEDURE seed_room_summary_benchmark()
BEGIN
    DECLARE v_room_id BIGINT;
    DECLARE v_writer_member_id BIGINT;
    DECLARE v_size INT;
    DECLARE v_place_count INT;
    DECLARE v_invite_suffix INT DEFAULT 1;
    DECLARE v_done INT DEFAULT 0;
    DECLARE room_sizes CURSOR FOR SELECT 100 UNION ALL SELECT 1000 UNION ALL SELECT 10000 UNION ALL SELECT 50000;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done = 1;

    IF EXISTS (SELECT 1 FROM plan_room WHERE invite_code LIKE 'BCH%') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Benchmark rooms already exist; refusing duplicate seed.';
    END IF;

    CREATE TEMPORARY TABLE bench_sequence (n INT NOT NULL PRIMARY KEY) ENGINE=MEMORY;
    INSERT INTO bench_sequence(n)
    SELECT 1 + ones.d + tens.d * 10 + hundreds.d * 100 + thousands.d * 1000 + ten_thousands.d * 10000
    FROM (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
          UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) ones
    CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
          UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) tens
    CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
          UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) hundreds
    CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
          UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) thousands
    CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
          UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) ten_thousands
    WHERE 1 + ones.d + tens.d * 10 + hundreds.d * 100 + thousands.d * 1000 + ten_thousands.d * 10000 <= 50000;

    OPEN room_sizes;
    room_loop: LOOP
        FETCH room_sizes INTO v_size;
        IF v_done = 1 THEN LEAVE room_loop; END IF;

        INSERT INTO plan_room(name, destination, start_date, end_date, invite_code, status,
                              opinion_deadline_at, created_at, modified_at)
        VALUES (CONCAT('summary perf ', v_size), 'Seoul', '2027-01-01', '2027-01-02',
                CONCAT('BCH', LPAD(v_invite_suffix, 5, '0')), 'PLANNING',
                DATE_ADD(NOW(6), INTERVAL 30 DAY), NOW(6), NOW(6));
        SET v_room_id = LAST_INSERT_ID();
        SET v_invite_suffix = v_invite_suffix + 1;

        INSERT INTO plan_room_member(plan_room_id, user_id, joined_at, last_seen_at, created_at, modified_at)
        SELECT v_room_id, u.id, DATE_SUB(NOW(6), INTERVAL 31 DAY), DATE_SUB(NOW(6), INTERVAL 30 DAY), NOW(6), NOW(6)
        FROM users u
        WHERE u.email REGEXP '^bench-vu-[0-9]{2}@local[.]test$';

        INSERT INTO plan_room_member(plan_room_id, user_id, joined_at, last_seen_at, created_at, modified_at)
        SELECT v_room_id, id, DATE_SUB(NOW(6), INTERVAL 31 DAY), DATE_SUB(NOW(6), INTERVAL 30 DAY), NOW(6), NOW(6)
        FROM users WHERE email = 'bench-writer@local.test';
        SET v_writer_member_id = LAST_INSERT_ID();
        SET v_place_count = FLOOR(v_size / 5);

        INSERT INTO place_candidate(plan_room_id, google_place_id, name, place_type, address,
                                    suggested_by, created_at, modified_at)
        SELECT v_room_id, CONCAT('bench-place-', v_room_id, '-', s.n), CONCAT('Benchmark place ', s.n),
               'RESTAURANT', 'Seoul', v_writer_member_id, NOW(6), NOW(6)
        FROM bench_sequence s WHERE s.n <= v_place_count;

        CREATE TEMPORARY TABLE bench_place_map (n INT NOT NULL PRIMARY KEY, place_id BIGINT NOT NULL) ENGINE=MEMORY;
        INSERT INTO bench_place_map(n, place_id)
        SELECT ROW_NUMBER() OVER (ORDER BY id), id
        FROM place_candidate
        WHERE plan_room_id = v_room_id AND google_place_id LIKE CONCAT('bench-place-', v_room_id, '-%');

        INSERT INTO change_log(plan_room_id, plan_room_member_id, entity_type, entity_id,
                               event_kind, action_status, summary, created_at, modified_at)
        SELECT v_room_id, v_writer_member_id,
               IF(MOD(s.n, 5) = 0, 'PLACE_CANDIDATE',
                  IF(MOD(s.n, 4) = 0, 'SCHEDULE_ITEM', 'AGENDA')),
               IF(MOD(s.n, 5) = 0, pm.place_id, s.n),
               CASE WHEN MOD(s.n, 5) = 0 THEN 'PLACE_REGISTERED'
                    WHEN MOD(s.n, 4) = 1 THEN 'AGENDA_OPENED'
                    WHEN MOD(s.n, 4) = 2 THEN 'AGENDA_RESOLVED'
                    WHEN MOD(s.n, 4) = 3 THEN 'SCHEDULE_CHANGED'
                    ELSE 'MEMBER_JOINED' END,
               IF(MOD(s.n, 4) = 2, 'UPDATE', 'CREATE'),
               CONCAT('Benchmark change ', s.n),
               DATE_SUB(NOW(6), INTERVAL 1 DAY) + INTERVAL s.n MICROSECOND,
               NOW(6)
        FROM bench_sequence s
        LEFT JOIN bench_place_map pm ON pm.n = s.n DIV 5
        WHERE s.n <= v_size;

        DROP TEMPORARY TABLE bench_place_map;
    END LOOP;
    CLOSE room_sizes;
    DROP TEMPORARY TABLE bench_sequence;
END$$
DELIMITER ;

CALL seed_room_summary_benchmark();
DROP PROCEDURE seed_room_summary_benchmark;
