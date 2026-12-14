-- 첨부 파일이 디스크에 없을 때 감사 권한자에게 보내는 알림 종류(API 명세서 1.15). 대상은 그 첨부가 붙은 거래 문서.
ALTER TABLE admin.notifications DROP CONSTRAINT ck_notifications_1;
ALTER TABLE admin.notifications ADD CONSTRAINT ck_notifications_1 CHECK (notification_type IN ('REVIEW_REQUESTED', 'REVIEW_REJECTED', 'INTEGRITY_ALERT', 'ALLOCATION_RELEASED', 'WARRANTY_EXPIRING', 'ATTACHMENT_MISSING'));
