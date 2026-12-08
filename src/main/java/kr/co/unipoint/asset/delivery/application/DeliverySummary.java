package kr.co.unipoint.asset.delivery.application;

import java.util.List;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProductRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesLineRef;

/**
 * 매출 문서 하나의 품목별 납품 진행 (F3). 납품 현황을 매출 문서로 찾을 때 준다.
 *
 * @param lines 품목 줄 번호 순
 */
public record DeliverySummary(List<DeliverySummaryLine> lines) {

    public DeliverySummary {
        lines = List.copyOf(lines);
    }

    /**
     * @param quantity 매출 수량
     * @param deliveredQuantity 누적 납품(기준일 이전 처리 + 납품 − 반품)
     * @param closedQuantity 잔량 마감한 수량
     * @param remainingQuantity 남은 수량
     */
    public record DeliverySummaryLine(
            SalesLineRef salesLine,
            ProductRef product,
            int quantity,
            int deliveredQuantity,
            int closedQuantity,
            int remainingQuantity) {}
}
