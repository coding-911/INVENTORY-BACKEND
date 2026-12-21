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

/** 위치 옮기기 요청 (API 목록 "위치 옮기기"). 상태·소유는 바꾸지 않는다. */
public record TransferRequest(
        @NotNull @MinDate LocalDate businessDate,
        String note,
        @NotEmpty List<@NotNull @Valid TransferLine> lines) {

    /**
     * @param fromLocationId 자사 창고 위치
     * @param toLocationId 자사 창고 위치
     * @param ownerType 없으면 OWN
     * @param equipmentIds 시리얼 제품이면 옮길 장비(수량만큼). 아니면 비운다
     */
    public record TransferLine(
            @NotNull UUID productId,
            @NotNull UUID fromLocationId,
            @NotNull UUID toLocationId,
            @NotNull StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
