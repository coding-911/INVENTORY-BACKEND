-- trash 모듈을 없앤다 (ADR-13, 디렉토리 구조 5절 규칙 5).
-- 삭제는 되돌리지 않고, 거래 문서 복구(PRJ-05)는 project가 trade_document_changes에 기록한다.
-- 삭제·복구 이력 테이블은 한 번도 쓰지 않아 비어 있다.

DROP TABLE trash.trash_events;
DROP SCHEMA trash;
