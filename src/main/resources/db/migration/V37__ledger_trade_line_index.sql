-- 금액 귀속 기준 "마지막 처리일"(#103, ⑳)과 원가 계산(#80)이 거래 품목으로 원장 행을 찾는다.
CREATE INDEX ix_ledger_entries_trade_line_id ON inventory.ledger_entries (trade_line_id);
