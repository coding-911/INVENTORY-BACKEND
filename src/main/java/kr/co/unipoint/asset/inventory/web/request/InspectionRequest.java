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

/** 검수 판정 요청 (API 목록 "검수 판정"). 같은 위치 안에서 상태만 바꾼다. */
public record InspectionRequest(
        @NotNull @MinDate LocalDate businessDate,
        String note,
        @NotEmpty List<@NotNull @Valid InspectionLine> lines) {

    /**
     * @param ownerType 없으면 OWN
     * @param fromCondition 검수 대기 또는 정상
     * @param toCondition 정상 또는 불량
     * @param equipmentIds 시리얼 제품이면 판정할 장비(수량만큼). 아니면 비운다
     * @param reason 정상 → 불량이면 필수
     */
    public record InspectionLine(
            @NotNull UUID productId,
            @NotNull UUID locationId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull StockCondition fromCondition,
            @NotNull StockCondition toCondition,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds,
            String reason) {}
}
