package kr.co.unipoint.asset.cost.web.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 응답 객체 {@code CostChange} (API 명세서 3절): 한 번에 한 대상을 바꾼 항목들.
 *
 * @param targetType {@code LINE_PRICE}·{@code EXTRA_COST}·{@code LOAN_FEE}·{@code OPENING_COST}·{@code
 *     UNPLANNED_RECEIPT_COST}
 * @param targetId 거래 품목·부대비용·대차 문서·원장 행
 * @param targetLabel 사람이 읽는 대상(예: "PO-1 1번 · 0123 UPS", "P-2026-000001 · 운송 · 2026-12-10")
 * @param link 열 화면: {@code TRADE_DOCUMENT}·{@code PROJECT}·{@code LOAN}·{@code STOCK_TRANSACTION}. 대상을 못 찾으면 null
 * @param currencyBefore 바꾸기 전 금액 항목(단가·금액)의 통화
 * @param currencyAfter 바꾼 뒤 금액 항목의 통화
 * @param fields 바뀐 항목들
 */
public record CostChangeResponse(
        UUID id,
        String targetType,
        UUID targetId,
        String targetLabel,
        Link link,
        String currencyBefore,
        String currencyAfter,
        List<CostChangeField> fields,
        String reason,
        UserRef changedBy,
        OffsetDateTime changedAt) {

    public record Link(String type, UUID id) {}

    /** @param field 바뀐 항목(예: {@code unitPrice}, {@code amount}). 넣으면 이전 값이, 비우거나 지우면 새 값이 null */
    public record CostChangeField(String field, String oldValue, String newValue) {}

    public record UserRef(UUID id, String name) {}
}
