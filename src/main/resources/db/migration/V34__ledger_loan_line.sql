-- 대차 받기·대여 출고·초기 재고의 원장 줄이 대차 품목을 가리킨다. 처리 취소가 그 품목의 받은·내보낸 수량을 되돌린다(#89).
ALTER TABLE inventory.ledger_entries ADD COLUMN loan_line_id uuid;

COMMENT ON COLUMN inventory.ledger_entries.loan_line_id IS '연결 대차 품목(참조)';
