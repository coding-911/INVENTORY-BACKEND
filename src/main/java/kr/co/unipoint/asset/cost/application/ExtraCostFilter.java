package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;

/**
 * 부대비용 목록 조건. 모두 선택.
 *
 * @param loanDocumentId 그 대차 문서에 연결한 비용(차입 대여료 합계 확인용)
 * @param costDateFrom 비용 발생일 부터(포함)
 * @param costDateTo 비용 발생일 까지(포함)
 */
public record ExtraCostFilter(
        UUID projectId,
        ExtraCostType costType,
        UUID loanDocumentId,
        UUID tradeDocumentId,
        LocalDate costDateFrom,
        LocalDate costDateTo) {}
