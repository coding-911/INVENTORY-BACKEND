-- 월 마감 상태와 마감·해제 동작은 정해진 값만 쓴다(테이블 정의서 4.4).
ALTER TABLE inventory.period_closings ADD CONSTRAINT ck_period_closings_1 CHECK (status IN ('OPEN', 'CLOSED'));
ALTER TABLE inventory.period_closing_events ADD CONSTRAINT ck_period_closing_events_1 CHECK (action IN ('CLOSE', 'REOPEN'));

-- 정합성 점검 결과: 같은 항목·대상의 열린 결과는 하나다(INV-78). 점검은 이 인덱스로 열린 결과를 찾아 마지막 발견 시각만 바꾼다(ON CONFLICT).
ALTER TABLE admin.integrity_check_results ADD CONSTRAINT ck_integrity_check_results_1 CHECK (resolved_at IS NULL OR resolved_at >= first_found_at);
CREATE UNIQUE INDEX ux_integrity_check_results_open ON admin.integrity_check_results (check_code, target_type, target_key) WHERE resolved_at IS NULL;
