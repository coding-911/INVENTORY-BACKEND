package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 실사 수량 입력 요청 (API 목록 "실사 수량 입력"). 보낸 품목만 바뀐다. */
public record StockCountLinesRequest(
        @NotNull Integer version, @NotEmpty List<@NotNull @Valid Line> lines) {

    /**
     * 품목 한 줄. 있는 품목은 {@code lineId}만, 장부에 없던 품목은 {@code lineId} 없이 제품·위치·상태·소유 구분(타사면 소유 업체)을 보낸다.
     *
     * @param recounted 다시 센 품목이면 true
     * @param serials 시리얼 제품이면 실물 수량만큼(읽지 못했거나 미확인이면 빈 값). 아니면 비운다
     */
    public record Line(
            UUID lineId,
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull @PositiveOrZero Integer countedQuantity,
            Boolean recounted,
            String note,
            List<@Size(max = 100) String> serials) {}
}
