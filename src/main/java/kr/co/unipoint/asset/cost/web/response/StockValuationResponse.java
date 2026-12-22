package kr.co.unipoint.asset.cost.web.response;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 창고 재고 평가액의 {@code data}: 제품별 페이지 목록(API 명세서 1.7)에 기준일·합계를 더한다. 금액은 문자열이다.
 *
 * @param closedPeriod 마감 때 저장한 값이면 그 달({@code 2026-11}). 지금 계산한 값이면 null
 * @param totalKrw 조건에 맞는 모든 제품(모든 페이지)의 평가액 합계
 * @param unknownQuantity 조건에 맞는 모든 제품의 단가 모르는 수량 합계
 */
public record StockValuationResponse(
        LocalDate asOfDate,
        String closedPeriod,
        String totalKrw,
        int unknownQuantity,
        List<ValuationItem> items,
        int page,
        int size,
        long totalCount) {

    /**
     * @param quantity 자사 소유 수량(대여처·수리처 포함, 모든 재고 상태)
     * @param movingAverageKrw 단가를 아는 재고의 원화 이동평균 단가. 없으면 null
     * @param amountKrw (수량 − 단가 모르는 수량) × 이동평균, 원 단위 반올림
     * @param unknownQuantity 단가를 모르는 수량(평가액에 넣지 않음)
     */
    public record ValuationItem(
            ValuationProduct product, int quantity, String movingAverageKrw, String amountKrw, int unknownQuantity) {}

    /** @param unit 제품 단위(예: EA) */
    public record ValuationProduct(UUID id, String itemCode, String productName, String unit, String categoryName) {}
}
