-- 대차 문서 API(⑱-1)를 열며 값 목록·유니크 제약을 걸고, 승인 상태·기준일 전 대차·뺀 품목 표시와 번호 시퀀스를 더한다. 지금까지 대차 행은 없다.
ALTER TABLE loan.loan_documents ADD COLUMN pre_cutover boolean NOT NULL DEFAULT false;
ALTER TABLE loan.loan_documents ADD COLUMN approval_status varchar(20);
ALTER TABLE loan.loan_documents ADD CONSTRAINT uq_loan_documents_loan_no UNIQUE (loan_no);
ALTER TABLE loan.loan_documents ADD CONSTRAINT ck_loan_documents_1 CHECK (direction IN ('IN', 'OUT'));
ALTER TABLE loan.loan_documents ADD CONSTRAINT ck_loan_documents_2 CHECK (settlement_method IN ('IN_KIND', 'CONVERT', 'RETURN_ORIGINAL'));
ALTER TABLE loan.loan_documents ADD CONSTRAINT ck_loan_documents_3 CHECK (status IN ('OPEN', 'SETTLED', 'CANCELLED'));
ALTER TABLE loan.loan_documents ADD CONSTRAINT ck_loan_documents_4 CHECK (approval_status IN ('REQUIRED', 'PENDING', 'APPROVED', 'REJECTED'));
-- 승인은 대여(OUT)이면서 기준일 전 대차가 아닌 문서에만 있다(INV-41)
ALTER TABLE loan.loan_documents ADD CONSTRAINT ck_loan_documents_5 CHECK ((approval_status IS NULL) = (direction = 'IN' OR pre_cutover));

ALTER TABLE loan.loan_lines ADD COLUMN deleted_at timestamptz;
ALTER TABLE loan.loan_lines ADD COLUMN deleted_by uuid;
ALTER TABLE loan.loan_lines ADD CONSTRAINT uq_loan_lines_loan_id_line_no UNIQUE (loan_id, line_no);
ALTER TABLE loan.loan_lines ADD CONSTRAINT ck_loan_lines_3 CHECK (moved_quantity >= 0 AND moved_quantity <= quantity);

CREATE SEQUENCE loan.sq_loan_documents_no;

COMMENT ON COLUMN loan.loan_documents.pre_cutover IS '기준일 전부터의 대차(승인 없이 초기 재고에 연결)';
COMMENT ON COLUMN loan.loan_documents.approval_status IS '대여 승인 상태(REQUIRED·PENDING·APPROVED·REJECTED, 차입·기준일 전 대차는 없음)';
COMMENT ON COLUMN loan.loan_lines.deleted_at IS '뺀 시각(문서 수정)';
COMMENT ON COLUMN loan.loan_lines.deleted_by IS '뺀 사람';
