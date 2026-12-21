-- 권한 설명을 화면 이름에 맞춘다: 삭제한 문서는 "되살리기", 첨부는 "삭제". 되살리기는 권한 문서에만 있고 설명에는 빠져 있었다.
UPDATE auth.permissions
SET description = '프로젝트·거래 문서 등록·수정·확정·취소·삭제, 삭제한 거래 문서 되살리기, 비교·복사, 첨부 올리기·삭제'
WHERE code = 'DOCUMENT_MANAGE';

UPDATE auth.permissions
SET description = '입고·출고·이동·검수·배정·납품·반품·교체·대차·실사·수리·보증, 처리 취소·정정, 폐기·대여 출고 요청, 삭제한 대차 문서 되살리기'
WHERE code = 'STOCK_OPERATE';
