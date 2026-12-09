-- 고객 반품 기록의 취소(처리 취소로 되돌림). 행은 지우지 않고 취소 시각·취소한 사람을 남긴다.
ALTER TABLE delivery.delivery_returns ADD COLUMN cancelled_at timestamptz;
ALTER TABLE delivery.delivery_returns ADD COLUMN cancelled_by uuid;

COMMENT ON COLUMN delivery.delivery_returns.cancelled_at IS '취소 시각(처리 취소)';
COMMENT ON COLUMN delivery.delivery_returns.cancelled_by IS '취소한 사람';
