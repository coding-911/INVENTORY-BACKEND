package kr.co.unipoint.asset.cost.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 부대비용 ({@code cost.extra_costs}, #91). 지우면 소프트 삭제한다(#92).
 *
 * @param terms 원래 통화 금액과 환율
 * @param tradeDocumentId 같은 프로젝트의 거래 문서. 없으면 null
 * @param loanDocumentId 대여료({@code RENTAL})는 차입 대차 문서 필수(INV-82)
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때만
 * @param version 저장된 행의 version. 새 비용은 0
 */
public record ExtraCost(
        UUID id,
        UUID projectId,
        ExtraCostType costType,
        PriceTerms terms,
        LocalDate costDate,
        UUID tradeDocumentId,
        UUID loanDocumentId,
        String note,
        ExtraCostBasis basis,
        LocalDate attributionDate,
        int version) {

    /** 원화 환산 금액: 원 단위 반올림(API 명세서 1.12). */
    public BigDecimal amountKrw() {
        return krw(terms);
    }

    /** 귀속일: 직접 입력이면 넣은 날, 아니면 비용 발생일. */
    public LocalDate attributedOn() {
        return basis == ExtraCostBasis.MANUAL ? attributionDate : costDate;
    }

    static BigDecimal krw(PriceTerms terms) {
        return terms.amount().multiply(terms.exchangeRate()).setScale(0, RoundingMode.HALF_UP);
    }
}
