-- 승인 알림 종류(REVIEW_APPROVED)를 더한다. 대상 화면의 승인 요청 결과(대상별 최근 요청)와, 처리가 끝난 요청의 요청 알림을 읽음으로 바꾸는 조회에 인덱스를 둔다.
ALTER TABLE admin.notifications DROP CONSTRAINT ck_notifications_1;
ALTER TABLE admin.notifications ADD CONSTRAINT ck_notifications_1 CHECK (notification_type IN ('REVIEW_REQUESTED', 'REVIEW_REJECTED', 'REVIEW_APPROVED', 'INTEGRITY_ALERT', 'ALLOCATION_RELEASED', 'WARRANTY_EXPIRING', 'ATTACHMENT_MISSING'));
CREATE INDEX ix_review_requests_target_id ON admin.review_requests (target_id);
CREATE INDEX ix_notifications_target_id ON admin.notifications (target_id);
