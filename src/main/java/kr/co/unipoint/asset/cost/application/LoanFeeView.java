package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LoanFeeBasis;

/**
 * 빌려준 대차의 대여료. 넣지 않았으면 loanDocumentId 말고는 null이다.
 *
 * @param amountKrw 원화 환산, 원 단위 반올림
 * @param attributionPeriod 귀속월. 마지막 정산일 기준인데 정산 전이면 null
 * @param locked 귀속월이 마감돼 고치거나 비울 수 없음(#103)
 * @param version 대여료가 없으면 null
 */
public record LoanFeeView(
        UUID loanDocumentId,
        BigDecimal amount,
        String currency,
        BigDecimal exchangeRate,
        LocalDate exchangeRateDate,
        BigDecimal amountKrw,
        LoanFeeBasis attributionBasis,
        LocalDate attributionDate,
        String attributionPeriod,
        boolean locked,
        Integer version) {}
