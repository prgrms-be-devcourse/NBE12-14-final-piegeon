-- 메모 보드의 메모 카테고리. 조율 방이 아닌 방에서만 쓴다 (ADR 0002)
-- 순서값은 일정 블록처럼 1000 간격으로 매기고, 같은 방 안에서 겹치지 않는다. 이름은 겹쳐도 된다
-- plan_room_member_id는 만든 멤버다. 멤버는 방을 나가도 행이 남으므로 지우지 않는다
CREATE TABLE memo_category (
    id                  BIGINT      NOT NULL AUTO_INCREMENT,
    plan_room_id        BIGINT      NOT NULL,
    name                VARCHAR(30) NOT NULL,
    sort_order          INT         NOT NULL,
    plan_room_member_id BIGINT      NOT NULL,
    created_at          DATETIME(6) NOT NULL,
    modified_at         DATETIME(6) NOT NULL,
    CONSTRAINT pk_memo_category PRIMARY KEY (id),
    CONSTRAINT uk_memo_category_room_order UNIQUE (plan_room_id, sort_order),
    CONSTRAINT fk_memo_category_plan_room FOREIGN KEY (plan_room_id) REFERENCES plan_room (id),
    CONSTRAINT fk_memo_category_member FOREIGN KEY (plan_room_member_id) REFERENCES plan_room_member (id)
) ENGINE = InnoDB;
