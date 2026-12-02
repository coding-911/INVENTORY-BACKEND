-- 품목군 코드는 삭제된 것과도 겹치지 않는다 (ADR-13). 동시에 같은 코드로 추가해도 DB가 막는다.
CREATE UNIQUE INDEX ux_product_categories_code ON product.product_categories (code);
