-- 부대비용·대여료 API(㉑)를 열며 값 목록·조건 제약(테이블 정의서 6.3·6.4)과 원화 환율 1(보강 제안 P3, INV-52)을 건다. 지금까지 두 테이블에 행은 없다.
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_1 CHECK (cost_type IN ('SHIPPING', 'INSTALL', 'RENTAL', 'OTHER'));
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_2 CHECK (exchange_rate > 0);
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_3 CHECK (cost_type <> 'RENTAL' OR loan_document_id IS NOT NULL);
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_4 CHECK (currency = 'KRW' OR exchange_rate_date IS NOT NULL);
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_5 CHECK (attribution_basis IN ('COST_DATE', 'MANUAL'));
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_6 CHECK ((attribution_basis = 'MANUAL') = (attribution_date IS NOT NULL));
ALTER TABLE cost.extra_costs ADD CONSTRAINT ck_extra_costs_krw_rate CHECK (currency <> 'KRW' OR exchange_rate = 1);

ALTER TABLE cost.loan_fees ADD CONSTRAINT ck_loan_fees_1 CHECK (exchange_rate > 0);
ALTER TABLE cost.loan_fees ADD CONSTRAINT ck_loan_fees_2 CHECK (currency = 'KRW' OR exchange_rate_date IS NOT NULL);
ALTER TABLE cost.loan_fees ADD CONSTRAINT ck_loan_fees_3 CHECK (attribution_basis IN ('SETTLED_DATE', 'DUE_DATE', 'MANUAL'));
ALTER TABLE cost.loan_fees ADD CONSTRAINT ck_loan_fees_4 CHECK ((attribution_basis = 'MANUAL') = (attribution_date IS NOT NULL));
ALTER TABLE cost.loan_fees ADD CONSTRAINT ck_loan_fees_krw_rate CHECK (currency <> 'KRW' OR exchange_rate = 1);

-- 금액 변경 이력은 바꾼 시각이 늦은 것부터 본다(뒤로 읽는다).
CREATE INDEX ix_cost_changes_changed_at_id ON cost.cost_changes (changed_at, id);
