package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 초기 재고 넣기 요청 (API 목록 "초기 재고 넣기").
 *
 * @param businessDate 기준일과 같아야 한다
 */
public record OpeningRequest(
        @NotNull @MinDate LocalDate businessDate,
        String note,
        @NotEmpty List<@NotNull @Valid OpeningLine> lines) {

    /**
     * @param ownerType 없으면 OWN
     * @param ownerPartnerId 타사 소유(THIRD_PARTY)면 소유 업체
     * @param loanLineId 대차가 걸린 재고(타사 소유, 대여처·고객사 현장)의 대차 품목. 그 밖의 재고면 비운다
     * @param serials 시리얼 제품이면 수량만큼(시리얼을 모르면 serialNo를 비운다). 아니면 비운다
     */
    public record OpeningLine(
            @NotNull UUID productId,
            @NotNull UUID locationId,
            @NotNull StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull @Positive Integer quantity,
            UUID loanLineId,
            List<@NotNull @Valid OpeningSerial> serials) {}

    /** @param serialNo 비우면 미확인 장비 */
    public record OpeningSerial(@Size(max = 100) String serialNo, String note) {}
}
