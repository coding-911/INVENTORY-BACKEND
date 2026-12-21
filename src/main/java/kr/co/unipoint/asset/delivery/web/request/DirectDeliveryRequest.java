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

/**
 * 현장 직납 요청 (API 목록 "현장 직납 기록").
 *
 * @param salesDocumentId 확정된 매출 문서
 * @param deliveryDate 현장 도착일
 * @param place 납품 장소
 */
public record DirectDeliveryRequest(
        @NotNull UUID salesDocumentId,
        @NotNull @MinDate LocalDate deliveryDate,
        @Size(max = 300) String place,
        String note,
        @NotEmpty List<@NotNull @Valid DirectLine> lines) {

    /**
     * @param salesLineId 이 매출 문서의 직납 품목
     * @param purchaseLineId 공급사 발주 품목(확정된 매입·선발주의 직납 품목, 같은 제품). 대차 품목과 둘 중 하나만 준다
     * @param loanLineId 차입 직납이면 대차 품목(진행 중인 ①② 방식 차입, 같은 제품)
     * @param quantity 현장에서 실제로 받은 수량
     * @param serials 시리얼 제품이면 수량만큼(모르면 serialNo를 비운다). 아니면 비운다
     */
    public record DirectLine(
            @NotNull UUID salesLineId,
            UUID purchaseLineId,
            UUID loanLineId,
            @NotNull @Positive Integer quantity,
            List<@NotNull @Valid DirectSerial> serials) {}

    public record DirectSerial(@Size(max = 100) String serialNo) {}
}
