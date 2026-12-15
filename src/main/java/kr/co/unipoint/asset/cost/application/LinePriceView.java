package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.TaxType;

/**
 * 거래 품목 하나의 단가 조회 결과. 단가가 없으면 금액 항목이 모두 null이다.
 *
 * @param lastFulfilledDate 이 품목으로 한 마지막 처리의 업무일. 귀속 기준이 마지막 처리일이면 이 날의 달에 귀속된다. 처리가 없으면 null
 * @param amountKrw 원화 환산 단가 × 수량, 원 단위 반올림(#79)
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때 넣은 날
 * @param attributionPeriod 귀속월({@code 2026-11}). 마지막 처리일 기준인데 처리가 없으면 null
 * @param locked 귀속월이 마감돼 바꾸거나 비울 수 없음(#103)
 */
public record LinePriceView(
        UUID tradeLineId,
        int lineNo,
        LocalDate lastFulfilledDate,
        BigDecimal unitPrice,
        String currency,
        BigDecimal exchangeRate,
        LocalDate exchangeRateDate,
        BigDecimal unitPriceKrw,
        BigDecimal amountKrw,
        TaxType taxType,
        LinePriceBasis attributionBasis,
        LocalDate attributionDate,
        String attributionPeriod,
        boolean locked,
        Integer version) {}
