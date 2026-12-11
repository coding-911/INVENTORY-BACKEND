-- 보증 API(㉔)를 열며 장비 1대에 보증 1건(INV-25)과 값 목록·날짜 순서 제약(테이블 정의서 5.2)을 건다. 지금까지 보증 행은 없다.
ALTER TABLE equipment.warranties ADD CONSTRAINT uq_warranties_equipment_id UNIQUE (equipment_id);
ALTER TABLE equipment.warranties ADD CONSTRAINT ck_warranties_1 CHECK (status IN ('CONFIRMED', 'UNKNOWN'));
ALTER TABLE equipment.warranties ADD CONSTRAINT ck_warranties_2 CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date);
ALTER TABLE equipment.warranties ADD CONSTRAINT ck_warranties_3 CHECK (basis IS NULL OR basis IN ('DELIVERY', 'MANUFACTURER', 'PURCHASE', 'MANUAL'));

-- 만료 알림(#95)은 같은 보증·같은 만료일에 한 번만 보낸다. 보낸 만료일을 남겨 두고, 만료일이 바뀌면 다시 보낸다.
ALTER TABLE equipment.warranties ADD COLUMN expiry_notified_end_date date;
COMMENT ON COLUMN equipment.warranties.expiry_notified_end_date IS '만료 알림을 보낸 만료일(만료일이 바뀌면 다시 알린다)';

-- 보증 목록의 만료일 범위·만료 알림 매일 작업.
CREATE INDEX ix_warranties_end_date ON equipment.warranties (end_date);

ALTER TABLE admin.notifications ADD CONSTRAINT ck_notifications_1 CHECK (notification_type IN ('REVIEW_REQUESTED', 'REVIEW_REJECTED', 'INTEGRITY_ALERT', 'ALLOCATION_RELEASED', 'WARRANTY_EXPIRING'));
