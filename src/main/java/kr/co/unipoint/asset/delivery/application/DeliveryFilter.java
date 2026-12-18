package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;

/**
 * 납품 현황 조건 (API 목록 "납품 현황"). 모두 없으면 그 조건을 보지 않는다.
 *
 * @param status 비우면 확정(POSTED)만
 * @param transactionId 이 창고 출고 처리 묶음의 회차(출고 정정이 납품 장소를 채울 때)
 * @param productId 이 제품 품목이 있는 회차
 * @param purchaseDocumentId 이 매입·선발주 문서 품목으로 직납한 회차
 */
public record DeliveryFilter(
        UUID projectId,
        UUID salesDocumentId,
        UUID customerId,
        DeliveryRoute route,
        List<DeliveryStatus> status,
        LocalDate deliveryDateFrom,
        LocalDate deliveryDateTo,
        UUID transactionId,
        UUID productId,
        UUID purchaseDocumentId) {

    public DeliveryFilter {
        status = status == null || status.isEmpty() ? List.of(DeliveryStatus.POSTED) : List.copyOf(status);
    }
}
