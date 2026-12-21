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

/**
 * 고객 반품 받기 요청 (API 목록 "고객 반품 받기").
 *
 * @param businessDate 반품 받은 날
 * @param locationId 받을 자사 창고 위치(검수 대기로 들어간다)
 * @param reason 반품 사유
 */
public record CustomerReturnRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID locationId,
        @NotBlank String reason,
        String note,
        @NotEmpty List<@NotNull @Valid CustomerReturnLine> lines) {

    /**
     * 시리얼 장비는 {@code equipmentId}만, 수량 제품은 {@code deliveryLineId}와 {@code quantity}를 보낸다.
     *
     * @param equipmentId 돌려받을 납품 완료 장비
     * @param deliveryLineId 돌려받을 납품 품목(수량 제품)
     * @param quantity 수량 제품의 반품 수량
     */
    public record CustomerReturnLine(
            UUID equipmentId, UUID deliveryLineId, @Positive Integer quantity) {}
}
