-- Item Code는 삭제된 것과도 겹치지 않는다 (API 명세서 1.9, INV-79). 동시에 같은 코드로 등록해도 DB가 막는다.
CREATE UNIQUE INDEX ux_products_item_code ON product.products (item_code);
