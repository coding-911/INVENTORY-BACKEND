package kr.co.unipoint.asset.cost.web.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.cost.application.OpeningCostChange;
import kr.co.unipoint.asset.cost.domain.OpeningCostBasis;

/**
 * 초기 재고 단가·발주 없이 입고 단가 넣기·고치기·비우기 (API 목록 같은 이름의 행, #81·#103·CO4).
 *
 * @param lines 바꿀 원장 행만 보낸다. 보낸 줄이 그 행 단가의 값 전체다(빠진 항목은 비운다)
 * @param reason 넣은 단가를 바꾸거나 비울 때 필수
 */
public record OpeningCostRequest(
        @NotEmpty @Size(max = 200) List<@Valid @NotNull OpeningCostLine> lines, String reason) {

    public List<OpeningCostChange> changes() {
        return lines.stream()
                .map(line -> new OpeningCostChange(
                        line.ledgerEntryId(),
                        line.unitCost(),
                        line.currency(),
                        line.exchangeRate(),
                        line.exchangeRateDate(),
                        line.note(),
                        line.attributionBasis(),
                        line.attributionDate(),
                        line.version()))
                .toList();
    }

    /**
     * @param ledgerEntryId 초기 재고 또는 발주 없이 입고 원장 행
     * @param unitCost 원래 통화 단가(문자열, 소수 넷째 자리까지). null이면 비운다
     * @param currency 없으면 원화
     * @param exchangeRate 원래 통화 1단위의 원화 값. 원화는 1(생략 가능), 외화는 필수
     * @param exchangeRateDate 외화면 필수
     * @param note 평가 근거
     * @param attributionBasis 초기 재고는 {@code CUTOVER_DATE}(기본)·{@code MANUAL}, 발주 없이 입고는 {@code RECEIPT_DATE}(기본)만
     * @param attributionDate {@code MANUAL}일 때만
     * @param version 지금 단가의 version. 단가가 없던 행은 생략
     */
    public record OpeningCostLine(
            @NotNull UUID ledgerEntryId,

            @Schema(type = "string", example = "650000") @DecimalMin("0") @Digits(integer = 15, fraction = 4)
            BigDecimal unitCost,

            @Pattern(regexp = "[A-Z]{3}") String currency,

            @Schema(type = "string", example = "1") @Digits(integer = 12, fraction = 6)
            BigDecimal exchangeRate,

            @MinDate LocalDate exchangeRateDate,
            @Size(max = 1000) String note,
            OpeningCostBasis attributionBasis,
            @MinDate LocalDate attributionDate,
            Integer version) {}
}
