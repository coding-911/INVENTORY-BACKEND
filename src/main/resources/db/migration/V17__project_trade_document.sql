-- 프로젝트 코드(P-연도-번호, 스탁은 STOCK)는 삭제된 프로젝트와도 겹치지 않는다(INV-65, 확정 사항 #97).
ALTER TABLE project.projects ADD CONSTRAINT uq_projects_project_code UNIQUE (project_code);

-- 같은 거래처 안에서 문서번호는 하나다. 취소·삭제된 문서도 포함한다(INV-31). 번호 없는 문서는 여럿일 수 있다.
CREATE UNIQUE INDEX ux_trade_documents_partner_docno ON project.trade_documents (partner_id, document_no)
    WHERE document_no IS NOT NULL;

-- 확정 문서에서 뺀 품목 줄은 지우지 않고 표시한다. 변경 이력이 줄을 가리키기 때문이다(재고 원장 처리 규칙 11.2).
ALTER TABLE project.trade_lines ADD COLUMN deleted_at timestamptz;
ALTER TABLE project.trade_lines ADD COLUMN deleted_by uuid;
COMMENT ON COLUMN project.trade_lines.deleted_at IS '삭제 시각';
COMMENT ON COLUMN project.trade_lines.deleted_by IS '삭제자';

-- 문서 안 줄 번호는 하나다. 뺀 줄의 번호도 다시 쓰지 않는다(테이블 정의서 5.5).
ALTER TABLE project.trade_lines ADD CONSTRAINT uq_trade_lines_document_id_line_no UNIQUE (document_id, line_no);

-- 스탁 상시 프로젝트(INV-65, 확정 사항 #65). 마이그레이션이 넣어 만든 사람이 없으므로 projects만 created_by NULL을 허용한다(기본 역할과 같다).
ALTER TABLE project.projects ALTER COLUMN created_by DROP NOT NULL;
COMMENT ON COLUMN project.projects.created_by IS '생성자 (스탁 프로젝트는 NULL)';
INSERT INTO project.projects (project_code, project_name) VALUES ('STOCK', '스탁');
