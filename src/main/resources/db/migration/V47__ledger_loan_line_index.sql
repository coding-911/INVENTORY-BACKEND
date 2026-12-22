-- 대차 품목으로 원장을 찾는 조회(대차의 입고·출고 이력, 차입 장비의 원가, 장비 목록의 대차 필터)가 원장 전체를 훑지 않게 한다.
CREATE INDEX ix_ledger_entries_loan_line_id ON inventory.ledger_entries (loan_line_id);
