-- 금액 묶음(UI/UX 남은 일 4).
-- 1) cost.opening_costs에 발주 없이 입고한 재고의 단가도 담는다. 귀속일은 입고일(RECEIPT_DATE)로 고정한다.
--    테이블 정의서 6.5의 제약이 Flyway에 빠져 있어 함께 건다(단가 범위·환율·환율 기준일·귀속 기준).
ALTER TABLE cost.opening_costs DROP CONSTRAINT IF EXISTS ck_opening_costs_1;
ALTER TABLE cost.opening_costs DROP CONSTRAINT IF EXISTS ck_opening_costs_2;
ALTER TABLE cost.opening_costs DROP CONSTRAINT IF EXISTS ck_opening_costs_3;
ALTER TABLE cost.opening_costs DROP CONSTRAINT IF EXISTS ck_opening_costs_4;
ALTER TABLE cost.opening_costs DROP CONSTRAINT IF EXISTS ck_opening_costs_5;
ALTER TABLE cost.opening_costs DROP CONSTRAINT IF EXISTS ck_opening_costs_krw_rate;
ALTER TABLE cost.opening_costs ADD CONSTRAINT ck_opening_costs_1 CHECK (unit_cost >= 0);
ALTER TABLE cost.opening_costs ADD CONSTRAINT ck_opening_costs_2 CHECK (exchange_rate > 0);
ALTER TABLE cost.opening_costs ADD CONSTRAINT ck_opening_costs_3 CHECK (currency = 'KRW' OR exchange_rate_date IS NOT NULL);
ALTER TABLE cost.opening_costs ADD CONSTRAINT ck_opening_costs_4 CHECK (attribution_basis IN ('CUTOVER_DATE', 'RECEIPT_DATE', 'MANUAL'));
ALTER TABLE cost.opening_costs ADD CONSTRAINT ck_opening_costs_5 CHECK ((attribution_basis = 'MANUAL') = (attribution_date IS NOT NULL));
ALTER TABLE cost.opening_costs ADD CONSTRAINT ck_opening_costs_krw_rate CHECK (currency <> 'KRW' OR exchange_rate = 1);
COMMENT ON TABLE cost.opening_costs IS '초기 재고·발주 없이 입고 단가';
-- 금액 변경 이력의 대상 유형에 UNPLANNED_RECEIPT_COST(22자)가 들어가게 넓힌다.
ALTER TABLE cost.cost_changes ALTER COLUMN target_type TYPE varchar(30);
ALTER TABLE cost.cost_changes DROP CONSTRAINT IF EXISTS ck_cost_changes_1;
ALTER TABLE cost.cost_changes ADD CONSTRAINT ck_cost_changes_1
    CHECK (target_type IN ('LINE_PRICE', 'EXTRA_COST', 'LOAN_FEE', 'OPENING_COST', 'UNPLANNED_RECEIPT_COST'));
COMMENT ON COLUMN cost.opening_costs.ledger_entry_id IS '초기 재고 또는 발주 없이 입고 원장 행';

-- 2) 월 마감 때 그달 말일 기준 창고 재고 평가액을 저장한다(CO7·ISS-4). 마감된 달의 말일 평가액은 이 값을 보인다.
--    창고 조건으로도 볼 수 있게 제품 × 위치마다 수량·단가 모르는 수량을 두고, 이동평균은 제품마다 같다.
CREATE TABLE cost.closing_valuations (
    id uuid NOT NULL DEFAULT uuidv7(),
    period char(7) NOT NULL,
    snapshot_version integer NOT NULL,
    product_id uuid NOT NULL,
    location_id uuid NOT NULL,
    quantity integer NOT NULL,
    unknown_quantity integer NOT NULL DEFAULT 0,
    moving_average_krw numeric(29,10),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_closing_valuations PRIMARY KEY (id),
    CONSTRAINT uq_closing_valuations_key UNIQUE (period, snapshot_version, product_id, location_id),
    CONSTRAINT ck_closing_valuations_1 CHECK (unknown_quantity >= 0)
);
ALTER TABLE cost.closing_valuations ADD CONSTRAINT fk_closing_valuations_product_id FOREIGN KEY (product_id) REFERENCES product.products (id);
ALTER TABLE cost.closing_valuations ADD CONSTRAINT fk_closing_valuations_location_id FOREIGN KEY (location_id) REFERENCES warehouse.locations (id);
CREATE INDEX ix_closing_valuations_product_id ON cost.closing_valuations (product_id);
CREATE INDEX ix_closing_valuations_location_id ON cost.closing_valuations (location_id);
COMMENT ON TABLE cost.closing_valuations IS '월 마감 평가액';
COMMENT ON COLUMN cost.closing_valuations.id IS 'ID';
COMMENT ON COLUMN cost.closing_valuations.period IS '마감한 달(YYYY-MM)';
COMMENT ON COLUMN cost.closing_valuations.snapshot_version IS '마감 스냅샷 버전(period_closings와 같음)';
COMMENT ON COLUMN cost.closing_valuations.product_id IS '제품';
COMMENT ON COLUMN cost.closing_valuations.location_id IS '위치';
COMMENT ON COLUMN cost.closing_valuations.quantity IS '그달 말일의 자사 소유 수량';
COMMENT ON COLUMN cost.closing_valuations.unknown_quantity IS '그중 단가 모르는 수량';
COMMENT ON COLUMN cost.closing_valuations.moving_average_krw IS '제품의 원화 이동평균 단가(단가 아는 재고가 없으면 비움)';
COMMENT ON COLUMN cost.closing_valuations.created_at IS '생성 시각';
