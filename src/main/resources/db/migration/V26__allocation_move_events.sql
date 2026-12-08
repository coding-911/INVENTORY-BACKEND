-- 배정 옮기기를 해제·배정과 구별해 기록하고 상대 배정을 잇는다(⑮-1 검수). 이전 옮기기 이력(해제·배정)은 그대로 둔다.
ALTER TABLE allocation.allocation_events ADD COLUMN related_allocation_id uuid;
COMMENT ON COLUMN allocation.allocation_events.related_allocation_id IS '옮김의 상대 배정';
ALTER TABLE allocation.allocation_events ADD CONSTRAINT fk_allocation_events_related_allocation_id
    FOREIGN KEY (related_allocation_id) REFERENCES allocation.allocations (id);
CREATE INDEX ix_allocation_events_related_allocation_id ON allocation.allocation_events (related_allocation_id);

ALTER TABLE allocation.allocation_events DROP CONSTRAINT ck_allocation_events_1;
ALTER TABLE allocation.allocation_events ADD CONSTRAINT ck_allocation_events_1
    CHECK (action IN ('ALLOCATE', 'CHANGE', 'RELEASE', 'CONSUME', 'CONVERT', 'MOVE_OUT', 'MOVE_IN'));
ALTER TABLE allocation.allocation_events ADD CONSTRAINT ck_allocation_events_2
    CHECK ((action IN ('MOVE_OUT', 'MOVE_IN')) = (related_allocation_id IS NOT NULL));
