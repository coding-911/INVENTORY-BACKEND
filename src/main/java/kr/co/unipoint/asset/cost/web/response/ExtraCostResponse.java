package kr.co.unipoint.asset.cost.web.response;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.ExtraCostBasis;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;

/**
 * 응답 객체 {@code ExtraCost} (API 명세서 3절). 금액은 문자열.
 *
 * @param amountKrw 원화 환산, 원 단위 반올림
 * @param tradeDocument 연결한 거래 문서. 없으면 null
 * @param loanDocument 연결한 대차 문서. 없으면 null
 * @param attributionPeriod 귀속월({@code 2026-12})
 * @param locked 귀속월이 마감돼 고치거나 지울 수 없음(#103)
 */
public record ExtraCostResponse(
        UUID id,
        ProjectRef project,
        ExtraCostType costType,
        String amount,
        String currency,
        String exchangeRate,
        LocalDate exchangeRateDate,
        String amountKrw,
        LocalDate costDate,
        CostTradeDocumentRef tradeDocument,
        CostLoanDocumentRef loanDocument,
        String note,
        ExtraCostBasis attributionBasis,
        LocalDate attributionDate,
        String attributionPeriod,
        boolean locked,
        int version) {

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    public record CostTradeDocumentRef(UUID id, String documentNo, String tradeType) {}

    public record CostLoanDocumentRef(UUID id, String loanNo, String direction) {}
}
