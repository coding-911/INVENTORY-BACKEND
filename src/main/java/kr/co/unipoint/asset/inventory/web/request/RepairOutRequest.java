package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 수리 보내기 요청 (API 목록 "수리 보내기").
 *
 * @param repairLocationId 수리처(외부 위치, 유형 REPAIR)
 */
public record RepairOutRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID repairLocationId,
        String note,
        @NotEmpty List<@NotNull @Valid RepairOutLine> lines) {

    /**
     * @param fromLocationId 자사 창고 위치
     * @param stockCondition 정상(AVAILABLE) 또는 불량(DEFECTIVE)
     * @param ownerType 없으면 OWN
     * @param equipmentIds 시리얼 제품이면 보낼 장비(수량만큼). 아니면 비운다
     */
    public record RepairOutLine(
            @NotNull UUID productId,
            @NotNull UUID fromLocationId,
            @NotNull StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
