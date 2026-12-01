-- 메모 카테고리 안에 멤버가 남기는 메모 (ADR 0002)
-- 순서값은 1000 간격으로 매기고, 같은 메모 카테고리 안에서 겹치지 않는다
-- plan_room_member_id는 쓴 멤버다. 메모 카테고리를 지우면 그 안의 메모를 먼저 지운다
CREATE TABLE memo_item (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    memo_category_id    BIGINT       NOT NULL,
    content             VARCHAR(500) NOT NULL,
    sort_order          INT          NOT NULL,
    plan_room_member_id BIGINT       NOT NULL,
    created_at          DATETIME(6)  NOT NULL,
    modified_at         DATETIME(6)  NOT NULL,
    CONSTRAINT pk_memo_item PRIMARY KEY (id),
    CONSTRAINT uk_memo_item_category_order UNIQUE (memo_category_id, sort_order),
    CONSTRAINT fk_memo_item_memo_category FOREIGN KEY (memo_category_id) REFERENCES memo_category (id),
    CONSTRAINT fk_memo_item_member FOREIGN KEY (plan_room_member_id) REFERENCES plan_room_member (id)
) ENGINE = InnoDB;
