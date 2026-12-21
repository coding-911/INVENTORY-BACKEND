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
 * 부대비용 넣기 (API 목록 "부대비용 넣기", #91·#103).
 *
 * @param amount 원래 통화 금액(문자열). 통화의 소수 자리(원화 0, 달러 2)까지
 * @param currency 없으면 원화
 * @param exchangeRate 원래 통화 1단위의 원화 값. 원화는 1(생략 가능), 외화는 필수
 * @param exchangeRateDate 외화면 필수
 * @param costDate 비용 발생일. 오늘까지
 * @param tradeDocumentId 같은 프로젝트의 거래 문서
 * @param loanDocumentId 대여료({@code RENTAL})는 빌려 온(차입) 대차 문서 필수(INV-82)
 * @param attributionBasis 없으면 {@code COST_DATE}
 * @param attributionDate {@code MANUAL}일 때만
 */
public record ExtraCostRequest(
        @NotNull UUID projectId,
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
        @MinDate LocalDate attributionDate) {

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
