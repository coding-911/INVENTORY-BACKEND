-- 장비 자체에 붙는 메모(예: 외관 손상). 장비 시리얼·메모 수정과 기준일 이전 납품 장비 등록에서 넣는다. 바꾸면 이전·새 값을 장비 이력에 남긴다.
ALTER TABLE equipment.equipment ADD COLUMN note text;
COMMENT ON COLUMN equipment.equipment.note IS '메모';
