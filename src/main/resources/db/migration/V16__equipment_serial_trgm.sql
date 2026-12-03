-- 장비 목록의 시리얼 부분 검색(serial_no ILIKE '%입력%')이 인덱스를 타게 한다(API 목록 "장비 목록").
-- 앞이 %인 검색은 B-tree를 못 타므로 3글자 조각(trigram) GIN 인덱스를 쓴다. 3자 이상 입력부터 탄다.
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;
CREATE INDEX ix_equipment_serial_no_trgm ON equipment.equipment USING gin (serial_no public.gin_trgm_ops);
