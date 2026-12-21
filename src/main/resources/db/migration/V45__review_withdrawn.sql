-- 승인 요청 "거둠"(RL4): 요청자가 거둔 요청과 대상이 취소·삭제·다시 세기로 닫힌 요청은 반려가 아니라 거둠(WITHDRAWN)으로 끝난다.
-- 지금까지 반려로 닫아 둔 것(알림·결정 이벤트 없이 사유 글로만 구분)을 거둠으로 옮긴다.
UPDATE admin.review_requests
SET status = 'WITHDRAWN'
WHERE status = 'REJECTED'
  AND ((request_type = 'COUNT_DIFFERENCE'
        AND (decision_reason LIKE '실사 취소: %' OR decision_reason = '실사 중 예외 처리로 다시 셉니다'))
    OR (request_type = 'LOAN_OUT' AND decision_reason IN ('대차 문서를 고쳐 다시 요청', '대차 문서 삭제')));

-- 동급 모델 정산 기록: 요청자가 거둔 기록 상태와, 기록을 만든 승인 요청(대기함이 처리가 끝난 요청의 내용을 이 기록으로 보인다).
ALTER TABLE loan.loan_settlements DROP CONSTRAINT ck_loan_settlements_3;
ALTER TABLE loan.loan_settlements ADD CONSTRAINT ck_loan_settlements_3
    CHECK (status IN ('PENDING_APPROVAL', 'POSTED', 'REJECTED', 'WITHDRAWN', 'CANCELLED'));
ALTER TABLE loan.loan_settlements ADD COLUMN review_request_id uuid;
COMMENT ON COLUMN loan.loan_settlements.review_request_id IS '이 기록을 만든 동급 모델 정산 승인 요청(없으면 NULL)';
COMMENT ON COLUMN loan.loan_settlements.status IS '상태(PENDING_APPROVAL·POSTED·REJECTED·WITHDRAWN·CANCELLED)';

-- 승인 대기 기록은 그 요청을 잇는다(문서마다 대기 중인 동급 모델 정산 요청은 하나다).
UPDATE loan.loan_settlements s
SET review_request_id = r.id
FROM loan.loan_lines l, admin.review_requests r
WHERE l.id = s.loan_line_id
  AND s.status = 'PENDING_APPROVAL'
  AND r.request_type = 'EQUIVALENT_SETTLEMENT'
  AND r.target_type = 'LOAN_DOCUMENT'
  AND r.target_id = l.loan_id
  AND r.status = 'PENDING';

COMMENT ON COLUMN admin.review_requests.status IS '상태(PENDING·APPROVED·REJECTED·WITHDRAWN·CONFIRMED)';
COMMENT ON COLUMN inventory.stock_transactions.status IS '상태(DRAFT 승인 대기·POSTED 확정·REJECTED 반려·WITHDRAWN 거둠)';
