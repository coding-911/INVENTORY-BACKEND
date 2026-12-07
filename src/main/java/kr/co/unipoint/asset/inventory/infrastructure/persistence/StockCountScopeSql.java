package kr.co.unipoint.asset.inventory.infrastructure.persistence;

/**
 * 실사 범위 행({@code inventory.stock_count_scopes})을 맞추는 SQL 조각 (재고 원장 처리 규칙 12.1 ①). 창고·품목군 범위는 고른 그대로 두고, 지금 위치의
 * 창고·제품의 품목군으로 맞춘다. 그래서 실사 중에 그 창고에 생긴 위치, 그 품목군에 생긴 제품도 잠긴다. 위치·제품은 기본 키로 한 행씩 찾는다.
 */
final class StockCountScopeSql {

    private StockCountScopeSql() {}

    /** 범위 행 {@code s}가 위치 식 {@code location}을 덮는지. */
    static String coversLocation(String s, String location) {
        return "(" + s + ".warehouse_id IS NULL AND " + s + ".location_id IS NULL OR " + s + ".location_id = "
                + location
                + " OR " + s + ".warehouse_id = (SELECT x.warehouse_id FROM warehouse.locations x WHERE x.id = "
                + location
                + "))";
    }

    /** 범위 행 {@code s}가 제품 식 {@code product}를 덮는지. */
    static String coversProduct(String s, String product) {
        return "(" + s + ".category_id IS NULL AND " + s + ".product_id IS NULL OR " + s + ".product_id = " + product
                + " OR " + s + ".category_id = (SELECT x.category_id FROM product.products x WHERE x.id = " + product
                + "))";
    }

    /** 범위 행 {@code s}가 재고 키(제품 식, 위치 식)를 덮는지. */
    static String covers(String s, String product, String location) {
        return coversLocation(s, location) + " AND " + coversProduct(s, product);
    }

    /** 범위 행 {@code s}의 위치 쪽이 창고 식 {@code warehouse}와 겹치는지(그 창고의 위치이거나 전체). */
    static String touchesWarehouse(String s, String warehouse) {
        return "(" + s + ".warehouse_id IS NULL AND " + s + ".location_id IS NULL OR " + s + ".warehouse_id = "
                + warehouse
                + " OR " + s + ".location_id IN (SELECT x.id FROM warehouse.locations x WHERE x.warehouse_id = "
                + warehouse + "))";
    }

    /** 범위 행 {@code s}의 제품 쪽이 품목군 식 {@code category}와 겹치는지(그 품목군의 제품이거나 전체). */
    static String touchesCategory(String s, String category) {
        return "(" + s + ".category_id IS NULL AND " + s + ".product_id IS NULL OR " + s + ".category_id = " + category
                + " OR " + s + ".product_id IN (SELECT x.id FROM product.products x WHERE x.category_id = " + category
                + "))";
    }
}
