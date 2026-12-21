package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 창고 재고 평가액 조회 조건. 모두 비우면 오늘 기준 자사 소유 재고 전체(대여처·수리처 포함).
 *
 * @param asOfDate 이 날짜까지의 처리로 계산한다. null이면 오늘
 * @param warehouseId 이 창고의 자사 창고 위치에 있는 재고만. 대여처·수리처는 빠진다
 * @param keyword Item Code·제품명에 들어간 글자
 * @param unknownOnly true면 단가 모르는 수량이 있는 제품만
 */
public record StockValuationFilter(
        LocalDate asOfDate, UUID categoryId, UUID productId, UUID warehouseId, String keyword, boolean unknownOnly) {

    StockValuationFilter on(LocalDate date) {
        return new StockValuationFilter(date, categoryId, productId, warehouseId, keyword, unknownOnly);
    }
}
