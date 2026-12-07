-- 실사 번호(count_no) SC-기준일-번호의 번호. 동시에 준비해도 겹치지 않게 시퀀스에서 받는다(테이블 정의서 4.5).
CREATE SEQUENCE inventory.sq_stock_counts_no;

-- 실사 번호는 하나다(테이블 정의서 4.5).
ALTER TABLE inventory.stock_counts ADD CONSTRAINT uq_stock_counts_count_no UNIQUE (count_no);

-- 반려 알림을 요청자와 함께 받을 사람. 실사 차이는 실사 담당자(재고 원장 처리 규칙 #61). 다른 요청은 비어 있다.
ALTER TABLE admin.review_requests ADD COLUMN also_notify_user_id uuid;
COMMENT ON COLUMN admin.review_requests.also_notify_user_id IS '반려 알림을 함께 받을 사람(실사 차이는 실사 담당자)';

-- 실사 목록은 기준일 최신순이 기본이다(API 목록 "실사 목록").
CREATE INDEX ix_stock_counts_base_date ON inventory.stock_counts (base_date);
