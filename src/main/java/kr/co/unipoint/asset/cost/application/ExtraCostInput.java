package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.ExtraCostBasis;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;

/**
 * 부대비용 넣기·고치기의 값 전체 (#91). 고칠 때도 모든 항목을 보낸다(빠진 선택 항목은 비운다).
 *
 * @param currency 없으면 원화
 * @param tradeDocumentId 같은 프로젝트의 거래 문서
 * @param loanDocumentId 대여료({@code RENTAL})는 차입 대차 문서 필수(INV-82)
 * @param attributionBasis 없으면 {@code COST_DATE}
 * @param attributionDate {@code MANUAL}일 때만
 */
public record ExtraCostInput(
        ExtraCostType costType,
        BigDecimal amount,
        String currency,
        BigDecimal exchangeRate,
        LocalDate exchangeRateDate,
        LocalDate costDate,
        UUID tradeDocumentId,
        UUID loanDocumentId,
        String note,
        ExtraCostBasis attributionBasis,
        LocalDate attributionDate) {}
