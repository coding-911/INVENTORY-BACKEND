-- 승인·확인 요청의 승인자. 요청할 때 APPROVE 권한자 한 명을 고르고, 그 사람에게 요청 알림(REVIEW_REQUESTED)이 간다.
-- 다른 APPROVE 권한자도 처리할 수 있다. 이 마이그레이션 전에 만든 요청은 비어 있다.
ALTER TABLE admin.review_requests ADD COLUMN reviewer_id uuid;
COMMENT ON COLUMN admin.review_requests.reviewer_id IS '승인자(요청할 때 지정)';
CREATE INDEX ix_review_requests_reviewer_id_status ON admin.review_requests (reviewer_id, status);
