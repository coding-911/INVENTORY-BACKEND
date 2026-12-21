package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 금액 변경 이력 조건. 모두 선택.
 *
 * @param targetType {@code LINE_PRICE}·{@code EXTRA_COST}·{@code LOAN_FEE}·{@code OPENING_COST}·{@code
 *     UNPLANNED_RECEIPT_COST}
 * @param tradeDocumentId 그 문서 품목의 단가와 그 문서에 연결한 부대비용
 * @param projectId 그 프로젝트 문서 품목의 단가, 그 프로젝트의 부대비용, 그 프로젝트를 가리키는 대차의 대여료
 * @param changedFrom 바꾼 날 부터(포함, 한국 시간)
 * @param changedTo 바꾼 날 까지(포함)
 */
public record CostChangeFilter(
        String targetType,
        UUID targetId,
        UUID tradeDocumentId,
        UUID projectId,
        UUID changedBy,
        LocalDate changedFrom,
        LocalDate changedTo) {}
