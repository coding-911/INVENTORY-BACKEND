-- 실사 번호(count_no) SC-기준일-번호의 번호. 동시에 준비해도 겹치지 않게 시퀀스에서 받는다(테이블 정의서 4.5).
CREATE SEQUENCE inventory.sq_stock_counts_no;

-- 실사 번호는 하나다(테이블 정의서 4.5).
ALTER TABLE inventory.stock_counts ADD CONSTRAINT uq_stock_counts_count_no UNIQUE (count_no);

-- 반려 알림을 요청자와 함께 받을 사람. 실사 차이는 실사 담당자(재고 원장 처리 규칙 #61). 다른 요청은 비어 있다.
ALTER TABLE admin.review_requests ADD COLUMN also_notify_user_id uuid;
COMMENT ON COLUMN admin.review_requests.also_notify_user_id IS '반려 알림을 함께 받을 사람(실사 차이는 실사 담당자)';

-- 실사 목록은 기준일 최신순이 기본이다(API 목록 "실사 목록").
CREATE INDEX ix_stock_counts_base_date ON inventory.stock_counts (base_date);

-- 실사 범위는 행마다 (창고·위치·전체) × (품목군·제품·전체)다. 창고·품목군은 고른 그대로 두고 잠금·시작 때 위치의 창고·제품의 품목군으로 맞춘다
-- (재고 원장 처리 규칙 12.1 ①). 범위 유형은 범위 행으로 알 수 있어 뺀다.
ALTER TABLE inventory.stock_counts DROP COLUMN scope_type;
ALTER TABLE inventory.stock_count_scopes ADD COLUMN warehouse_id uuid;
ALTER TABLE inventory.stock_count_scopes ADD COLUMN category_id uuid;
COMMENT ON COLUMN inventory.stock_count_scopes.warehouse_id IS '창고(그 창고의 모든 위치)';
COMMENT ON COLUMN inventory.stock_count_scopes.category_id IS '품목군(그 품목군의 모든 제품)';
ALTER TABLE inventory.stock_count_scopes ADD CONSTRAINT fk_stock_count_scopes_warehouse_id FOREIGN KEY (warehouse_id) REFERENCES warehouse.warehouses (id);
ALTER TABLE inventory.stock_count_scopes ADD CONSTRAINT fk_stock_count_scopes_category_id FOREIGN KEY (category_id) REFERENCES product.product_categories (id);
CREATE INDEX ix_stock_count_scopes_warehouse_id ON inventory.stock_count_scopes (warehouse_id);
CREATE INDEX ix_stock_count_scopes_category_id ON inventory.stock_count_scopes (category_id);
