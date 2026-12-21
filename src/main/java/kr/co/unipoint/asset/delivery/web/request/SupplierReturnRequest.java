package kr.co.unipoint.asset.delivery.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 공급사에 반품 요청 (API 목록 "공급사에 반품"). 출처는 {@code purchaseDocumentId}·{@code unplannedReceiptId} 중 하나다.
 *
 * @param purchaseDocumentId 확정·완료된 매입·선발주 문서
 * @param unplannedReceiptId 발주 외 입고 처리 묶음
 * @param reasonCode 교환 요청(다시 받음)·환불(주문 수량을 줄임)
 */
public record SupplierReturnRequest(
        @NotNull @MinDate LocalDate businessDate,
        UUID purchaseDocumentId,
        UUID unplannedReceiptId,
        @NotNull SupplierReturnReason reasonCode,
        @NotBlank String reason,
        String note,
        @NotEmpty List<@NotNull @Valid SupplierReturnLine> lines) {

    public enum SupplierReturnReason {
        EXCHANGE_REQUEST,
        REFUND
    }

    /**
     * @param tradeLineId 문서 품목(문서 출처일 때)
     * @param productId 제품(발주 외 입고 출처일 때)
     * @param locationId 내보낼 자사 창고 위치
     * @param stockCondition 정상·검수 대기·불량. 없으면 정상
     * @param equipmentIds 시리얼 제품이면 돌려보낼 장비(수량만큼). 아니면 비운다
     */
    public record SupplierReturnLine(
            UUID tradeLineId,
            UUID productId,
            @NotNull UUID locationId,
            StockCondition stockCondition,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
