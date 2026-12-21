package kr.co.unipoint.asset.cost.web.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.cost.domain.LoanFeeBasis;

/**
 * 대여료 넣기·고치기·비우기 (API 목록 "대여료 넣기·고치기·비우기 (빌려준 경우)"). 보낸 값이 대여료 전체다(빠진 항목은 비운다).
 *
 * @param amount 원래 통화 금액(문자열). null이면 비운다
 * @param currency 없으면 원화
 * @param attributionBasis 없으면 {@code SETTLED_DATE}(마지막 정산일)
 * @param attributionDate {@code MANUAL}일 때만
 * @param version 지금 대여료의 version. 없던 대여료는 생략
 * @param reason 넣은 대여료를 바꾸거나 비울 때 필수
 */
public record LoanFeeRequest(
        @Schema(type = "string", example = "300000")
        @DecimalMin(value = "0", inclusive = false)
        @Digits(integer = 16, fraction = 4)
        BigDecimal amount,

        @Pattern(regexp = "[A-Z]{3}") String currency,

        @Schema(type = "string", example = "1") @Digits(integer = 12, fraction = 6)
        BigDecimal exchangeRate,

        @MinDate LocalDate exchangeRateDate,
        LoanFeeBasis attributionBasis,
        @MinDate LocalDate attributionDate,
        Integer version,
        @Size(max = 1000) String reason) {}
