package kr.co.unipoint.asset.inventory.web.response;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.application.StockCountView.LineView;
import kr.co.unipoint.asset.inventory.application.StockCountView.ScopeView;
import kr.co.unipoint.asset.inventory.domain.StockCountScopeType;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;

/**
 * 실사 (응답 객체 {@code StockCount}, API 명세서 3절).
 *
 * @param approvedBy 차이를 승인한 사람. 차이 없이 끝났으면 null
 * @param adjustmentTransactionId 차이를 반영한 실사 조정 처리
 * @param lines 상세 조회에서만. 목록에서는 null
 */
public record StockCountResponse(
        UUID id,
        String countNo,
        StockCountScopeType scopeType,
        List<ScopeView> scopes,
        LocalDate baseDate,
        UserRef assignee,
        StockCountStatus status,
        OffsetDateTime startedAt,
        UserRef approvedBy,
        OffsetDateTime approvedAt,
        UUID adjustmentTransactionId,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt,
        List<LineView> lines,
        int version) {}
