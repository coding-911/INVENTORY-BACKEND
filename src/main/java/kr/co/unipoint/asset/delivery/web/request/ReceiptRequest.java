package kr.co.unipoint.asset.delivery.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 발주 입고 요청 (API 목록 "발주 입고").
 *
 * @param tradeDocumentId 확정된 발주서·선발주
 * @param referenceNo 거래명세서 번호
 */
public record ReceiptRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID tradeDocumentId,
        @Size(max = 100) String referenceNo,
        String note,
        @NotEmpty List<@NotNull @Valid ReceiptLine> lines) {

    /**
     * @param locationId 자사 창고 위치
     * @param stockCondition 정상·검수 대기·불량. 없으면 검수 대기
     * @param serials 시리얼 제품이면 수량만큼(모르면 serialNo를 비운다). 아니면 비운다
     * @param closeRemaining 이 입고 뒤 남은 잔량을 마감한다. {@code CLOSING}이 있어야 하고 사유가 필요하다. 없으면 false
     * @param closeReason 잔량 마감 사유
     */
    public record ReceiptLine(
            @NotNull UUID tradeLineId,
            @NotNull UUID locationId,
            StockCondition stockCondition,
            @NotNull @Positive Integer quantity,
            List<@NotNull @Valid ReceiptSerial> serials,
            Boolean closeRemaining,
            String closeReason) {}

    /**
     * @param serialNo 모르면 비운다(미확인)
     * @param replacesEquipmentId 교환 요청으로 이 발주에 반품한 장비 대신 받으면 그 장비. 없으면 비운다
     */
    public record ReceiptSerial(@Size(max = 100) String serialNo, UUID replacesEquipmentId) {}
}
