package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 재고 조정 요청 (API 목록 "재고 조정 (이번 달 조정)", 오류 조정 #63).
 *
 * @param businessDate 열린 달의 날짜. 7일 제한은 없다
 * @param sourceTransactionId 바로잡는 원래 처리(필수). 마감된 달의 확정된 처리 묶음
 * @param reason 사유(필수)
 */
public record AdjustmentRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID sourceTransactionId,
        @NotBlank String reason,
        String note,
        @NotEmpty List<@NotNull @Valid AdjustmentLine> lines) {

    /**
     * @param quantityDelta 0이 아님. 늘리면 +, 줄이면 −
     * @param ownerPartnerId 타사 소유면 소유 업체
     * @param tradeLineId 원래 처리가 발주 입고면 그 발주 품목(선택). 있으면 품목의 처리 수량도 같은 만큼 고친다(#62)
     * @param equipmentIds 시리얼 제품을 줄이면 뺄 장비(수량만큼). 아니면 비운다
     * @param serials 시리얼 제품을 늘리면 새 장비의 시리얼(수량만큼, 모르면 빈 값). 아니면 비운다
     */
    public record AdjustmentLine(
            @NotNull UUID productId,
            @NotNull UUID locationId,
            @NotNull StockCondition stockCondition,
            @NotNull OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull Integer quantityDelta,
            UUID tradeLineId,
            List<@NotNull UUID> equipmentIds,
            List<@Size(max = 100) String> serials) {}
}
