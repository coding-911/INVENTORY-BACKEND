-- 창고 코드·위치 코드는 삭제된 것과도 겹치지 않는다 (테이블 정의서 3.6·3.7, API 명세서 1.9). 동시에 같은 코드로 등록해도 DB가 막는다.
CREATE UNIQUE INDEX ux_warehouses_warehouse_code ON warehouse.warehouses (warehouse_code);
CREATE UNIQUE INDEX ux_locations_location_code ON warehouse.locations (location_code);
