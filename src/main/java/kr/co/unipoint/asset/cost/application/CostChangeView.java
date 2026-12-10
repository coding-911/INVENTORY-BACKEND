package kr.co.unipoint.asset.cost.application;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 금액 변경 이력 한 줄.
 *
 * @param targetId 거래 품목·부대비용·대차 문서·원장 행
 * @param targetLabel 사람이 읽는 대상(예: "PO-1 1번 · 0123 UPS", "P-2026-000001 · 운송 · 2026-12-10", "LN-20261210-000001",
 *     "ST-20261031-000001 · 0123 UPS")
 * @param link 열 화면: 거래 문서({@code TRADE_DOCUMENT})·프로젝트({@code PROJECT})·대차({@code LOAN})·처리 묶음({@code
 *     STOCK_TRANSACTION})
 * @param field 바뀐 항목(예: {@code unitPrice}, {@code amount}, {@code currency})
 */
public record CostChangeView(
        UUID id,
        String targetType,
        UUID targetId,
        String targetLabel,
        Link link,
        String field,
        String oldValue,
        String newValue,
        String reason,
        UserRef changedBy,
        OffsetDateTime changedAt) {

    public record Link(String type, UUID id) {}

    public record UserRef(UUID id, String name) {}
}
