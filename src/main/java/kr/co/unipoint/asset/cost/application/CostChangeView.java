package kr.co.unipoint.asset.cost.application;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 금액 변경 이력 한 건: 한 번에 한 대상을 바꾼 항목들(CO10).
 *
 * @param id 묶음의 첫 항목 id
 * @param targetId 거래 품목·부대비용·대차 문서·원장 행
 * @param targetLabel 사람이 읽는 대상(예: "PO-1 1번 · 0123 UPS", "P-2026-000001 · 운송 · 2026-12-10", "LN-20261210-000001",
 *     "ST-20261031-000001 · 0123 UPS")
 * @param link 열 화면: 거래 문서({@code TRADE_DOCUMENT})·프로젝트({@code PROJECT})·대차({@code LOAN})·처리 묶음({@code
 *     STOCK_TRANSACTION})
 * @param currencyBefore 바꾸기 전 금액 항목의 통화. 원화가 기본이다
 * @param currencyAfter 바꾼 뒤 금액 항목의 통화
 * @param fields 바뀐 항목들. 넣은 순서
 */
public record CostChangeView(
        UUID id,
        String targetType,
        UUID targetId,
        String targetLabel,
        Link link,
        String currencyBefore,
        String currencyAfter,
        List<Field> fields,
        String reason,
        UserRef changedBy,
        OffsetDateTime changedAt) {

    public CostChangeView withCurrencies(String before, String after) {
        return new CostChangeView(
                id, targetType, targetId, targetLabel, link, before, after, fields, reason, changedBy, changedAt);
    }

    public record Link(String type, UUID id) {}

    /** @param field 바뀐 항목(예: {@code unitPrice}, {@code amount}, {@code currency}) */
    public record Field(String field, String oldValue, String newValue) {}

    public record UserRef(UUID id, String name) {}
}
