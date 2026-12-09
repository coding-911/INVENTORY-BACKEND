-- 승인 대기 처리(폐기 요청)의 요청 줄. 승인하면 이 줄대로 원장 줄을 쓰고(그때 날짜로), 반려하면 원장 없이 남는다.
-- 처리 묶음 상태에 반려(REJECTED)가 생긴다(상태 값 검사는 v2 제약).
CREATE TABLE inventory.draft_lines (
    id uuid NOT NULL DEFAULT uuidv7(),
    transaction_id uuid NOT NULL,
    line_no integer NOT NULL,
    product_id uuid NOT NULL,
    location_id uuid NOT NULL,
    stock_condition varchar(20) NOT NULL,
    owner_type varchar(20) NOT NULL DEFAULT 'OWN',
    owner_partner_id uuid,
    quantity_delta integer NOT NULL,
    equipment_id uuid,
    CONSTRAINT pk_draft_lines PRIMARY KEY (id),
    CONSTRAINT uq_draft_lines_transaction_id_line_no UNIQUE (transaction_id, line_no),
    CONSTRAINT ck_draft_lines_1 CHECK (stock_condition IN ('AVAILABLE', 'INSPECTION', 'DEFECTIVE', 'IN_REPAIR')),
    CONSTRAINT ck_draft_lines_2 CHECK (owner_type IN ('OWN', 'THIRD_PARTY')),
    CONSTRAINT ck_draft_lines_3 CHECK ((owner_type = 'OWN' AND owner_partner_id IS NULL) OR (owner_type = 'THIRD_PARTY' AND owner_partner_id IS NOT NULL)),
    CONSTRAINT ck_draft_lines_4 CHECK (quantity_delta <> 0)
);
ALTER TABLE inventory.draft_lines ADD CONSTRAINT fk_draft_lines_transaction_id FOREIGN KEY (transaction_id) REFERENCES inventory.stock_transactions (id);
ALTER TABLE inventory.draft_lines ADD CONSTRAINT fk_draft_lines_product_id FOREIGN KEY (product_id) REFERENCES product.products (id);
ALTER TABLE inventory.draft_lines ADD CONSTRAINT fk_draft_lines_location_id FOREIGN KEY (location_id) REFERENCES warehouse.locations (id);
ALTER TABLE inventory.draft_lines ADD CONSTRAINT fk_draft_lines_owner_partner_id FOREIGN KEY (owner_partner_id) REFERENCES partner.partners (id);
ALTER TABLE inventory.draft_lines ADD CONSTRAINT fk_draft_lines_equipment_id FOREIGN KEY (equipment_id) REFERENCES equipment.equipment (id);
CREATE INDEX ix_draft_lines_product_id ON inventory.draft_lines (product_id);
CREATE INDEX ix_draft_lines_location_id ON inventory.draft_lines (location_id);
CREATE INDEX ix_draft_lines_owner_partner_id ON inventory.draft_lines (owner_partner_id);
CREATE INDEX ix_draft_lines_equipment_id ON inventory.draft_lines (equipment_id);
COMMENT ON TABLE inventory.draft_lines IS '승인 대기 처리의 요청 줄';
COMMENT ON COLUMN inventory.draft_lines.id IS 'ID (UUID v7, 앱에서 생성. DB 기본값도 v7, PostgreSQL 18)';
COMMENT ON COLUMN inventory.draft_lines.transaction_id IS '처리 묶음(승인 대기)';
COMMENT ON COLUMN inventory.draft_lines.line_no IS '행 번호';
COMMENT ON COLUMN inventory.draft_lines.product_id IS '제품';
COMMENT ON COLUMN inventory.draft_lines.location_id IS '위치';
COMMENT ON COLUMN inventory.draft_lines.stock_condition IS '재고 상태';
COMMENT ON COLUMN inventory.draft_lines.owner_type IS '소유 구분(자사/타사)';
COMMENT ON COLUMN inventory.draft_lines.owner_partner_id IS '타사 소유 업체';
COMMENT ON COLUMN inventory.draft_lines.quantity_delta IS '승인하면 쓸 수량 증감';
COMMENT ON COLUMN inventory.draft_lines.equipment_id IS '개별 장비';
COMMENT ON COLUMN inventory.stock_transactions.status IS '상태(승인 대기/확정/반려)';
