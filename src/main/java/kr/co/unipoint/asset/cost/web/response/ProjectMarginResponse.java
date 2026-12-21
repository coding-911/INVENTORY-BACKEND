package kr.co.unipoint.asset.cost.web.response;

import java.util.List;
import java.util.UUID;

/**
 * 프로젝트 금액·마진의 {@code data} (재고 원장 처리 규칙 14절). 금액은 원화 문자열이고 줄마다 원 단위로 반올림한 뒤 더한다. 원가를 모르는 수량은 금액에 넣지
 * 않고 수량과 경고({@code COST_UNKNOWN})로 따로 준다.
 *
 * @param planned 예정: 매출 문서 × 판매 단가, 원가 = 매입·선발주 + 배정 재고 평가액 + 부대비용
 * @param actual 실제: (납품 − 반품) × 판매 단가, 원가 = 나간 물건의 원가 + 부대비용
 * @param warnings 원가 모름({@code COST_UNKNOWN})·단가 없음({@code PRICE_MISSING})
 * @param products 제품별(Item Code 순). 부대비용은 넣지 않는다
 */
public record ProjectMarginResponse(
        UUID projectId,
        MarginSummary planned,
        MarginSummary actual,
        List<MarginWarning> warnings,
        List<ProductMargin> products) {

    /**
     * @param costKrw 원가(부대비용 포함, 원가를 모르는 수량 제외)
     * @param marginRate 마진 ÷ 매출 × 100, 소수 첫째 자리. 매출이 0이면 null
     * @param unknownCostQuantity 원가를 모르는 수량(예정: 단가 없는 매입 품목·평가할 수 없는 배정, 실제: 원가를 모르는 납품)
     */
    public record MarginSummary(
            String salesKrw,
            String costKrw,
            String extraCostKrw,
            String marginKrw,
            String marginRate,
            int unknownCostQuantity) {}

    /** @param type {@code COST_UNKNOWN}·{@code PRICE_MISSING} */
    public record MarginWarning(String type, MarginProduct product, String detail) {}

    public record MarginProduct(UUID id, String itemCode, String productName) {}

    /**
     * @param allocatedStock 이 프로젝트의 매입·선발주에서 오지 않은 배정(보유 재고·다른 발주의 예정 물량)
     * @param plannedMarginKrw 예정 매출 − 매입 − 배정 재고 평가액
     * @param actualMarginKrw 실제 매출 − 실제 원가
     */
    public record ProductMargin(
            MarginProduct product,
            MarginSales sales,
            MarginPurchase purchase,
            MarginAllocatedStock allocatedStock,
            MarginActualCost actualCost,
            String plannedMarginKrw,
            String actualMarginKrw) {}

    /**
     * @param quantity 문서 수량 − 마감 수량
     * @param deliveredQuantity 기준일 이전 처리 + 납품 − 반품
     */
    public record MarginSales(
            int quantity,
            String amountKrw,
            int deliveredQuantity,
            String deliveredAmountKrw,
            List<MarginSalesLine> lines) {}

    /** 단가가 없으면 단가·금액이 null. */
    public record MarginSalesLine(
            UUID tradeLineId,
            UUID documentId,
            String documentNo,
            int lineNo,
            int quantity,
            int deliveredQuantity,
            String unitPriceKrw,
            String amountKrw,
            String deliveredAmountKrw) {}

    public record MarginPurchase(int quantity, String amountKrw, List<MarginPurchaseLine> lines) {}

    /** @param tradeType {@code PURCHASE}·{@code PRE_ORDER} */
    public record MarginPurchaseLine(
            UUID tradeLineId,
            UUID documentId,
            String documentNo,
            String tradeType,
            int lineNo,
            int quantity,
            String unitPriceKrw,
            String amountKrw) {}

    public record MarginAllocatedStock(int quantity, String amountKrw, int unknownQuantity) {}

    /**
     * @param quantity 실제 납품 수량
     * @param bases 원가 근거 {@code SERIAL_RECEIPT}·{@code OPENING}·{@code UNPLANNED_RECEIPT}·{@code DIRECT}·{@code MOVING_AVERAGE}·{@code
     *     LOAN_CONVERT}·{@code LOAN_REPAY}
     */
    public record MarginActualCost(int quantity, String amountKrw, List<String> bases, int unknownQuantity) {}
}
