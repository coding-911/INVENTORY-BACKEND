-- 예정 배정과 재고 처리 연결(⑮-2): 배정 이력이 그 이력을 만든 재고 처리 묶음을 가리킨다(입고·검수 전환, 출고 소진, 자동 해제).
-- 처리 취소가 이 묶음으로 전환·소진을 되돌린다. 전환 이력도 옮김처럼 상대 배정(전환 전 ↔ 전환 뒤)을 잇는다. 지금까지 전환 이력은 없다.
ALTER TABLE allocation.allocation_events ADD COLUMN transaction_id uuid;
COMMENT ON COLUMN allocation.allocation_events.transaction_id IS '이 이력을 만든 재고 처리 묶음';
ALTER TABLE allocation.allocation_events ADD CONSTRAINT fk_allocation_events_transaction_id
    FOREIGN KEY (transaction_id) REFERENCES inventory.stock_transactions (id);
CREATE INDEX ix_allocation_events_transaction_id ON allocation.allocation_events (transaction_id);

ALTER TABLE allocation.allocation_events DROP CONSTRAINT ck_allocation_events_2;
ALTER TABLE allocation.allocation_events ADD CONSTRAINT ck_allocation_events_2
    CHECK ((action IN ('MOVE_OUT', 'MOVE_IN', 'CONVERT')) = (related_allocation_id IS NOT NULL));
COMMENT ON COLUMN allocation.allocation_events.related_allocation_id IS '옮김·전환의 상대 배정';
