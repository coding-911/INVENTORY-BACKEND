-- 증빙 첨부 API(㉖)를 열며 첨부 테이블 제약(INV-86, #104)을 건다. 지금까지 첨부 행은 없다.
-- 대상은 거래 문서 하나로 시작한다(API 명세서 1.15). 형식은 서버가 판정한 값만, 크기는 1바이트~20MB.
ALTER TABLE importing.files ADD CONSTRAINT ck_files_1 CHECK (target_type IN ('TRADE_DOCUMENT'));
ALTER TABLE importing.files ADD CONSTRAINT ck_files_2 CHECK (content_type IN ('application/pdf', 'image/jpeg', 'image/png'));
ALTER TABLE importing.files ADD CONSTRAINT ck_files_3 CHECK (size_bytes BETWEEN 1 AND 20971520);
ALTER TABLE importing.files ADD CONSTRAINT ck_files_4 CHECK ((deleted_at IS NULL) = (deleted_by IS NULL));
-- 첨부 하나는 디스크 파일 하나이고 파일을 공유하지 않는다(INV-86).
ALTER TABLE importing.files ADD CONSTRAINT uq_files_storage_key UNIQUE (storage_key);
