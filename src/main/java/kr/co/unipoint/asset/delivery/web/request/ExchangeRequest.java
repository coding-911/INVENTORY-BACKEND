package kr.co.unipoint.asset.delivery.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 교체해 주기 요청 (API 목록 "교체해 주기").
 *
 * @param businessDate 교체한 날
 * @param reason 교체 사유
 */
public record ExchangeRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotBlank String reason,
        String note,
        @NotEmpty List<@NotNull @Valid ExchangeItem> items) {

    /**
     * @param returnedEquipmentId 회수할 납품 완료 장비
     * @param receiveLocationId 회수 장비를 받을 자사 창고 위치(검수 대기)
     * @param replacementEquipmentId 내줄 장비. 같은 제품의 자사 창고 정상 재고
     * @param warranty 대체 장비의 보증 기간. 없으면 회수 장비의 보증을 승계한다
     */
    public record ExchangeItem(
            @NotNull UUID returnedEquipmentId,
            @NotNull UUID receiveLocationId,
            @NotNull UUID replacementEquipmentId,
            @Valid ExchangeWarranty warranty) {}

    public record ExchangeWarranty(
            @NotNull @MinDate LocalDate startDate,
            @NotNull @MinDate LocalDate endDate) {}
}
