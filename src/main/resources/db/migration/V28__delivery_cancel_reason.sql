-- 직납 취소 사유(창고 출고 취소는 처리 취소 묶음에 사유가 있다). 납품 현황은 납품일 순으로 본다.
ALTER TABLE delivery.deliveries ADD COLUMN cancel_reason text;
COMMENT ON COLUMN delivery.deliveries.cancel_reason IS '직납 취소 사유';
CREATE INDEX ix_deliveries_delivery_date ON delivery.deliveries (delivery_date);
