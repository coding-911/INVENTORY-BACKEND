-- 대차 정산 API(⑱-3)를 열며 정산 기록의 값 목록·제약과 취소 사유를 더하고, 정산 수량이 받은·내보낸 수량을 넘지 않게 한다(점검 C15). 지금까지 정산 기록은 없다.
ALTER TABLE loan.loan_settlements ADD COLUMN cancel_reason text;
ALTER TABLE loan.loan_settlements ADD CONSTRAINT ck_loan_settlements_2 CHECK (method IN ('IN_KIND', 'CONVERT', 'RETURN_ORIGINAL'));
ALTER TABLE loan.loan_settlements ADD CONSTRAINT ck_loan_settlements_3 CHECK (status IN ('PENDING_APPROVAL', 'POSTED', 'REJECTED', 'CANCELLED'));
-- 전환이면 거래 문서, 장비가 있으면 한 대씩
ALTER TABLE loan.loan_settlements ADD CONSTRAINT ck_loan_settlements_4 CHECK (method <> 'CONVERT' OR trade_document_id IS NOT NULL);
ALTER TABLE loan.loan_settlements ADD CONSTRAINT ck_loan_settlements_5 CHECK (equipment_id IS NULL OR quantity = 1);
ALTER TABLE loan.loan_lines ADD CONSTRAINT ck_loan_lines_4 CHECK (settled_quantity <= moved_quantity);

COMMENT ON COLUMN loan.loan_settlements.cancel_reason IS '취소 사유(재고가 움직이지 않은 전환의 취소. 처리 묶음이 있는 정산은 그 취소 묶음에 사유가 있다)';

-- 대차 문서 상세의 관련 처리(처리 묶음 목록 sourceId 조건)
CREATE INDEX ix_stock_transactions_source_id ON inventory.stock_transactions (source_id);
