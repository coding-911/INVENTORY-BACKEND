package kr.co.unipoint.asset.cost.domain;

import java.util.UUID;

/**
 * 금액 변경 이력 한 줄 ({@code cost.cost_changes}, #91·INV-83).
 *
 * @param targetType {@code LINE_PRICE}·{@code EXTRA_COST}·{@code LOAN_FEE}·{@code OPENING_COST}·{@code
 *     UNPLANNED_RECEIPT_COST}
 * @param targetId 거래 품목·부대비용·대차 문서·원장 행
 */
public record CostChange(
        String targetType,
        UUID targetId,
        String field,
        String oldValue,
        String newValue,
        String reason,
        UUID changedBy) {}
