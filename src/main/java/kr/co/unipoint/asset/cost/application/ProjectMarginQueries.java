package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Product;

/**
 * 프로젝트 금액·마진 계산에 쓰는 읽기(재고 원장 처리 규칙 14절, #79·#80). 원장 행은 확정된 것만 보고, 취소된 행과 취소 행은 처리가 없던 것으로 뺀다. 단가는
 * 원화 단가({@code unit_price_krw})다.
 */
public interface ProjectMarginQueries {

    /** 삭제되지 않은 프로젝트인지. */
    boolean exists(UUID projectId);

    /** 프로젝트의 취소·삭제되지 않은 거래 문서에서 빼지 않은 품목. 문서 날짜 → 문서 → 줄 번호 순. */
    List<TradeLine> tradeLines(UUID projectId);

    /**
     * 이 프로젝트를 대상으로 한 배정. 수량은 프로젝트 몫으로 남은 수량이다: 활성·소진이면 배정 수량, 해제면 소진 수량(해제 전에 쓴 것)에서 다음 출처로 전환해 나간
     * 수량을 뺀다(전환하면 같은 수량의 새 배정이 생긴다, #88). 0 이하인 행도 준다.
     */
    List<AllocatedRow> allocations(UUID projectId);

    /** 프로젝트 매출 품목 중 창고 경유 품목의 출고(+)·고객 반품(−) 원장 행. 자사·타사 소유 모두. */
    List<IssueRow> warehouseIssues(UUID projectId);

    /** 프로젝트의 확정된 현장 직납 품목. 수량은 납품 − 반품이고 0인 행은 뺀다. */
    List<DirectRow> directDeliveries(UUID projectId);

    /** 이 프로젝트로 기록한 교체의 장비 쌍. */
    List<ExchangeRow> exchanges(UUID projectId);

    /** 장비마다 개별 원가를 찾을 단서. 고른 장비 모두에 값을 준다. */
    Map<UUID, EquipmentCost> equipmentCosts(Collection<UUID> equipmentIds);

    /** 고른 대차 품목의 확정된 현물 상환·매입 전환 정산. */
    List<SettlementRow> settlements(Collection<UUID> loanLineIds);

    /** 프로젝트의 삭제되지 않은 부대비용 원화 합계. 없으면 0. */
    BigDecimal extraCosts(UUID projectId);

    /** 고른 제품. */
    Map<UUID, Product> products(Collection<UUID> productIds);

    /**
     * @param tradeType {@code PURCHASE}·{@code SALES}·{@code PRE_ORDER}
     * @param route {@code WAREHOUSE}·{@code DIRECT}
     * @param unitPriceKrw 단가가 없으면 null
     */
    record TradeLine(
            UUID id,
            UUID documentId,
            String documentNo,
            String tradeType,
            int lineNo,
            UUID productId,
            int quantity,
            int openingFulfilledQuantity,
            int fulfilledQuantity,
            int closedQuantity,
            String route,
            BigDecimal unitPriceKrw) {}

    /**
     * @param ownerType {@code OWN}·{@code THIRD_PARTY}. 예정 배정은 null
     * @param sourceTradeLineId 발주 예정 물량에서 온 배정(전환된 것 포함)의 발주 품목
     * @param sourcePriceKrw 그 발주 품목의 단가. 없으면 null
     */
    record AllocatedRow(
            UUID productId,
            UUID equipmentId,
            String ownerType,
            UUID sourceTradeLineId,
            BigDecimal sourcePriceKrw,
            int quantity) {}

    /** @param quantity 출고면 +, 고객 반품이면 − */
    record IssueRow(UUID salesLineId, UUID productId, String ownerType, UUID equipmentId, int quantity) {}

    /**
     * @param purchasePriceKrw 직납 발주 품목의 단가. 차입 직납이거나 단가가 없으면 null
     * @param loanLineId 차입 직납이면 대차 품목
     */
    record DirectRow(
            UUID salesLineId,
            UUID productId,
            UUID equipmentId,
            int quantity,
            UUID purchaseLineId,
            BigDecimal purchasePriceKrw,
            UUID loanLineId) {}

    record ExchangeRow(UUID productId, UUID returnedEquipmentId, UUID replacementEquipmentId) {}

    /**
     * 장비의 개별 원가 단서. 찾는 순서: 마지막으로 값이 매겨져 들어온 자사 원장 행(발주 입고 {@code SERIAL_RECEIPT}·초기 재고 {@code
     * OPENING}·발주 없이 입고 {@code UNPLANNED_RECEIPT}·매입 전환 {@code LOAN_CONVERT}) → 직납 발주 품목({@code DIRECT}) → 빌려 온 대차 품목.
     *
     * @param basis 앞의 두 단서를 찾았으면 그 근거, 아니면 null
     * @param priceKrw basis의 단가. 단가가 없으면 null
     * @param loanLineId basis가 null이고 빌려 온 장비면 그 대차 품목
     */
    record EquipmentCost(String basis, BigDecimal priceKrw, UUID loanLineId) {}

    /**
     * @param method {@code IN_KIND}·{@code CONVERT}
     * @param equipmentId 현물 상환으로 내준 우리 장비(시리얼)
     * @param convertPriceKrw 매입 전환 문서에서 같은 제품 품목의 단가(수량 가중 평균). 없으면 null
     */
    record SettlementRow(UUID loanLineId, String method, int quantity, UUID equipmentId, BigDecimal convertPriceKrw) {}
}
