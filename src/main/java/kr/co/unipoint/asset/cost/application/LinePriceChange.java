package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.TaxType;

/**
 * 품목 하나의 단가 넣기·고치기·비우기.
 *
 * @param unitPrice null이면 비운다(다른 항목은 보지 않는다)
 * @param currency 없으면 원화
 * @param attributionBasis 없으면 문서 일자
 * @param version 지금 단가의 version. 단가가 없으면 null
 */
public record LinePriceChange(
        UUID tradeLineId,
        BigDecimal unitPrice,
        String currency,
        BigDecimal exchangeRate,
        LocalDate exchangeRateDate,
        TaxType taxType,
        LinePriceBasis attributionBasis,
        LocalDate attributionDate,
        Integer version) {}
