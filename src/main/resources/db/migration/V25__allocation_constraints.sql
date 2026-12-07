-- 배정 API(⑮-1)를 열며 배정 테이블의 값 목록·조건 제약과 보강 제안 P1·P2(배정)를 건다. 지금까지 배정 행은 없다.
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_3 CHECK (target_type IN ('PROJECT', 'LOAN_REPAY'));
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_4 CHECK ((target_type = 'PROJECT' AND project_id IS NOT NULL) OR (target_type = 'LOAN_REPAY' AND loan_document_id IS NOT NULL));
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_5 CHECK (source_type IN ('STOCK', 'RECEIVED', 'PLANNED'));
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_6 CHECK (source_type = 'STOCK' OR source_trade_line_id IS NOT NULL);
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_7 CHECK (owner_type IS NULL OR owner_type IN ('OWN', 'THIRD_PARTY'));
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_8 CHECK (status IN ('ACTIVE', 'RELEASED', 'CONSUMED'));
ALTER TABLE allocation.allocation_events ADD CONSTRAINT ck_allocation_events_1 CHECK (action IN ('ALLOCATE', 'CHANGE', 'RELEASE', 'CONSUME', 'CONVERT'));

-- P1 장비 1대에 활성 배정 1건(INV-24). 동시에 배정하면 이 인덱스가 하나만 남긴다.
CREATE UNIQUE INDEX ux_allocations_active_equipment
    ON allocation.allocations (equipment_id)
    WHERE status = 'ACTIVE' AND equipment_id IS NOT NULL;
-- P2 시리얼 장비 배정은 수량 1(INV-19)
ALTER TABLE allocation.allocations ADD CONSTRAINT ck_allocations_equipment_unit CHECK (equipment_id IS NULL OR quantity = 1);
