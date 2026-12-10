-- 동급 모델 정산(⑱-3b): 승인 전 요청 내용을 대차 문서에 둔다. 대차 문서 하나에 승인 대기 요청은 하나뿐이다(승인 요청 v2 제약 ux_review_requests_pending).
ALTER TABLE loan.loan_documents ADD COLUMN pending_settlement jsonb;

COMMENT ON COLUMN loan.loan_documents.pending_settlement IS '승인 대기 중인 동급 모델 정산 요청(승인하면 그날 날짜로 다시 검사해 반영하고 비운다)';
