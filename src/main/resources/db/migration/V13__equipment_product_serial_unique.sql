-- 같은 제품 안에서 시리얼은 하나다(테이블 정의서 5.1, INV-17). 초기 재고·입고가 동시에 같은 시리얼을 넣어도 DB가 막는다.
CREATE UNIQUE INDEX ux_equipment_product_serial ON equipment.equipment (product_id, serial_no) WHERE serial_no IS NOT NULL;
