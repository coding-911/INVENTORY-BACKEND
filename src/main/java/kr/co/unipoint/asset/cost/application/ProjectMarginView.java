package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * 프로젝트 금액·마진 (재고 원장 처리 규칙 14절, #79·#80). 금액은 원화이고 줄마다 원 단위로 반올림한 뒤 더한다. 원가를 모르는 수량은 금액에 넣지 않고 수량과
 * 경고로 따로 준다(0으로 지어내지 않는다).
 */
public record ProjectMarginView(
        UUID projectId, Summary planned, Summary actual, List<Warning> warnings, List<ProductMargin> products) {

    /**
     * @param costKrw 원가(부대비용 포함). 원가를 모르는 수량은 빠져 있다
     * @param marginRate 마진 ÷ 매출 × 100, 소수 첫째 자리. 매출이 0이면 null
     * @param unknownCostQuantity 원가를 모르는 수량
     */
    public record Summary(
            BigDecimal salesKrw,
            BigDecimal costKrw,
            BigDecimal extraCostKrw,
            BigDecimal marginKrw,
            BigDecimal marginRate,
            int unknownCostQuantity) {}

    /** @param type {@code COST_UNKNOWN}·{@code PRICE_MISSING} */
    public record Warning(String type, Product product, String detail) {}

    public record Product(UUID id, String itemCode, String productName) {}

    /**
     * @param plannedMarginKrw 예정 매출 − 매입 − 배정 재고 평가액(부대비용 제외)
     * @param actualMarginKrw 실제 매출 − 실제 원가(부대비용 제외)
     */
    public record ProductMargin(
            Product product,
            Sales sales,
            Purchase purchase,
            AllocatedStock allocatedStock,
            ActualCost actualCost,
            BigDecimal plannedMarginKrw,
            BigDecimal actualMarginKrw) {}

    /**
     * @param quantity 문서 수량 − 마감 수량
     * @param deliveredQuantity 기준일 이전 처리 + 유효 납품(납품 − 반품)
     */
    public record Sales(
            int quantity,
            BigDecimal amountKrw,
            int deliveredQuantity,
            BigDecimal deliveredAmountKrw,
            List<SalesLine> lines) {}

    /** 단가가 없으면 단가·금액이 null. */
    public record SalesLine(
            UUID tradeLineId,
            UUID documentId,
            String documentNo,
            int lineNo,
            int quantity,
            int deliveredQuantity,
            BigDecimal unitPriceKrw,
            BigDecimal amountKrw,
            BigDecimal deliveredAmountKrw) {}

    /** @param quantity 문서 수량 − 마감 수량 */
    public record Purchase(int quantity, BigDecimal amountKrw, List<PurchaseLine> lines) {}

    /** @param tradeType {@code PURCHASE}·{@code PRE_ORDER} */
    public record PurchaseLine(
            UUID tradeLineId,
            UUID documentId,
            String documentNo,
            String tradeType,
            int lineNo,
            int quantity,
            BigDecimal unitPriceKrw,
            BigDecimal amountKrw) {}

    /** 이 프로젝트의 매입·선발주에서 오지 않은 배정(보유 재고, 다른 발주의 예정 물량). */
    public record AllocatedStock(int quantity, BigDecimal amountKrw, int unknownQuantity) {}

    /**
     * @param quantity 실제 납품 수량(기준일 이전 처리 포함)
     * @param bases 원가 근거: {@code SERIAL_RECEIPT}·{@code OPENING}·{@code UNPLANNED_RECEIPT}·{@code DIRECT}·{@code MOVING_AVERAGE}·{@code
     *     LOAN_CONVERT}·{@code LOAN_REPAY}
     */
    public record ActualCost(int quantity, BigDecimal amountKrw, List<String> bases, int unknownQuantity) {}
}
