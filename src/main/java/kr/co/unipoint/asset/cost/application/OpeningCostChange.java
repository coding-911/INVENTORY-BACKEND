package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.OpeningCostBasis;

/**
 * 초기 재고 원장 행 하나의 단가 넣기·고치기·비우기 (#81).
 *
 * @param unitCost null이면 비운다(다른 항목은 보지 않는다)
 * @param currency 없으면 원화
 * @param note 평가 근거
 * @param attributionBasis 없으면 기준일
 * @param version 지금 단가의 version. 단가가 없으면 null
 */
public record OpeningCostChange(
        UUID ledgerEntryId,
        BigDecimal unitCost,
        String currency,
        BigDecimal exchangeRate,
        LocalDate exchangeRateDate,
        String note,
        OpeningCostBasis attributionBasis,
        LocalDate attributionDate,
        Integer version) {}
