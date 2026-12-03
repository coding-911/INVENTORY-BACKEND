-- 처리 번호(transaction_no) ST-업무날짜-번호의 번호. 동시에 처리해도 겹치지 않게 시퀀스에서 받는다(테이블 정의서 4.1).
CREATE SEQUENCE inventory.sq_stock_transactions_no;

-- 처리 이력 목록은 업무 날짜 최신순이 기본이다(API 목록 "처리 묶음 목록").
CREATE INDEX ix_stock_transactions_business_date ON inventory.stock_transactions (business_date);

-- 처리 줄 목록도 업무 날짜로 거르고 최신순으로 정렬한다(API 목록 "처리 줄 목록").
CREATE INDEX ix_ledger_entries_business_date ON inventory.ledger_entries (business_date);
