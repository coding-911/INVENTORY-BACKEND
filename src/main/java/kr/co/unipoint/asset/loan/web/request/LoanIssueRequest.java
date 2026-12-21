package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 대여 출고 요청 (API 목록 "대여 출고").
 *
 * @param toLocationId 빌려 가는 업체의 대여처 위치
 */
public record LoanIssueRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID toLocationId,
        String note,
        @NotEmpty List<@NotNull @Valid LoanIssueLine> lines) {

    /**
     * @param fromLocationId 자사 창고 위치
     * @param equipmentIds 시리얼 제품이면 수량만큼. 아니면 비운다
     */
    public record LoanIssueLine(
            @NotNull UUID loanLineId,
            @NotNull UUID fromLocationId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
