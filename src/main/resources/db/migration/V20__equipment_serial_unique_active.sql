-- 입고 취소된 장비는 들어온 적이 없는 기록이라 시리얼 겹침에서 뺀다(INV-17). 입고를 취소·정정한 뒤 같은 시리얼로 다시 입고할 수 있다.
DROP INDEX equipment.ux_equipment_product_serial;
CREATE UNIQUE INDEX ux_equipment_product_serial ON equipment.equipment (product_id, serial_no)
    WHERE serial_no IS NOT NULL AND status <> 'RECEIPT_CANCELLED';
