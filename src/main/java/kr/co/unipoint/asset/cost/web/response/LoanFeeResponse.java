package kr.co.unipoint.asset.cost.web.response;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LoanFeeBasis;

/**
 * 응답 객체 {@code LoanFee} (API 명세서 3절): 빌려준 대차의 대여료. 넣지 않았으면 loanDocumentId 말고는 null(locked는 false).
 *
 * @param amountKrw 원화 환산, 원 단위 반올림
 * @param attributionPeriod 귀속월. 마지막 정산일 기준인데 정산 전이면 null
 * @param locked 귀속월이 마감돼 바꾸거나 비울 수 없음(#103)
 */
public record LoanFeeResponse(
        UUID loanDocumentId,
        String amount,
        String currency,
        String exchangeRate,
        LocalDate exchangeRateDate,
        String amountKrw,
        LoanFeeBasis attributionBasis,
        LocalDate attributionDate,
        String attributionPeriod,
        boolean locked,
        Integer version) {}
