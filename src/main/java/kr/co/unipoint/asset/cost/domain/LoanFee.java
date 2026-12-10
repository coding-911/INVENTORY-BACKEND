package kr.co.unipoint.asset.cost.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 빌려준 대차의 대여료 ({@code cost.loan_fees}, INV-68). 대차 문서 하나에 하나, 비우면 행을 지운다(#92). 수익이라 프로젝트 마진에는 넣지 않는다.
 *
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때만
 * @param version 저장된 행의 version. 새 대여료는 0
 */
public record LoanFee(
        UUID loanDocumentId, PriceTerms terms, LoanFeeBasis basis, LocalDate attributionDate, int version) {

    /** 원화 환산 금액: 원 단위 반올림. */
    public BigDecimal amountKrw() {
        return ExtraCost.krw(terms);
    }
}
