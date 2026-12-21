package kr.co.unipoint.asset.cost.web.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.cost.application.ExtraCostInput;
import kr.co.unipoint.asset.cost.domain.ExtraCostBasis;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;

/**
 * 부대비용 고치기 (API 목록 "부대비용 고치기"). 프로젝트는 바꾸지 않고, 나머지는 값 전체를 보낸다(빠진 선택 항목은 비운다). 항목은 {@link
 * ExtraCostRequest}와 같다.
 *
 * @param version 지금 비용의 version
 * @param reason 바뀐 것이 있으면 필수
 */
public record ExtraCostUpdateRequest(
        @NotNull ExtraCostType costType,

        @NotNull
        @Schema(type = "string", example = "150000")
        @DecimalMin(value = "0", inclusive = false)
        @Digits(integer = 16, fraction = 4)
        BigDecimal amount,

        @Pattern(regexp = "[A-Z]{3}") String currency,

        @Schema(type = "string", example = "1") @Digits(integer = 12, fraction = 6)
        BigDecimal exchangeRate,

        @MinDate LocalDate exchangeRateDate,
        @NotNull @MinDate LocalDate costDate,
        UUID tradeDocumentId,
        UUID loanDocumentId,
        @Size(max = 1000) String note,
        ExtraCostBasis attributionBasis,
        @MinDate LocalDate attributionDate,
        @NotNull Integer version,
        @Size(max = 1000) String reason) {

    public ExtraCostInput toInput() {
        return new ExtraCostInput(
                costType,
                amount,
                currency,
                exchangeRate,
                exchangeRateDate,
                costDate,
                tradeDocumentId,
                loanDocumentId,
                note,
                attributionBasis,
                attributionDate);
    }
}
