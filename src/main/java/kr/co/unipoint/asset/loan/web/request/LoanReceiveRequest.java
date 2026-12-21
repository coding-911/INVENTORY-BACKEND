package kr.co.unipoint.asset.loan.web.request;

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
 * 차입 받기 요청 (API 목록 "차입 받기").
 *
 * @param locationId 자사 창고 위치, 또는 원물 반환(③) 방식이면 고객사 현장 위치(직접 임시 설치)
 * @param projectId 고객사 현장으로 받으면 필수. 장비에 적는다
 */
public record LoanReceiveRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID locationId,
        UUID projectId,
        String note,
        @NotEmpty List<@NotNull @Valid LoanReceiveLine> lines) {

    /**
     * @param stockCondition 자사 창고면 정상·검수 대기·불량, 고객사 현장이면 정상
     * @param serials 시리얼 제품이면 수량만큼(모르면 serialNo를 비운다). 아니면 비운다
     */
    public record LoanReceiveLine(
            @NotNull UUID loanLineId,
            @NotNull StockCondition stockCondition,
            @NotNull @Positive Integer quantity,
            List<@NotNull @Valid LoanReceiveSerial> serials) {}

    /** @param serialNo 모르면 비운다(미확인) */
    public record LoanReceiveSerial(@Size(max = 100) String serialNo) {}
}
