package kr.co.unipoint.asset.cost.web.response;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.TaxType;

/**
 * 응답 객체 {@code LinePrice} (API 명세서 3절). 금액은 문자열이다. 단가가 없는 품목은 {@code tradeLineId}·{@code lineNo}·
 * {@code lastFulfilledDate}만 있다.
 *
 * @param lastFulfilledDate 이 품목으로 한 마지막 처리의 업무일. 귀속 기준이 마지막 처리일이면 이 날의 달에 귀속된다. 처리가 없으면 null
 * @param unitPrice 원래 통화 단가(소수 4자리)
 * @param unitPriceKrw 원화 환산 단가(소수 4자리)
 * @param amountKrw 원화 환산 단가 × 수량, 원 단위 반올림(#79)
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때 넣은 날
 * @param attributionPeriod 귀속월({@code 2026-11}). 마지막 처리일 기준인데 처리가 없으면 null
 * @param locked 귀속월이 마감돼 바꾸거나 비울 수 없음(#103)
 * @param version 단가가 없으면 null
 */
public record LinePriceResponse(
        UUID tradeLineId,
        int lineNo,
        LocalDate lastFulfilledDate,
        String unitPrice,
        String currency,
        String exchangeRate,
        LocalDate exchangeRateDate,
        String unitPriceKrw,
        String amountKrw,
        TaxType taxType,
        LinePriceBasis attributionBasis,
        LocalDate attributionDate,
        String attributionPeriod,
        boolean locked,
        Integer version) {}
