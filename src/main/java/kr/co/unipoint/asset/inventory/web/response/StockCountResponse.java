package kr.co.unipoint.asset.inventory.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewSummary;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.application.StockCountView.LineView;
import kr.co.unipoint.asset.inventory.application.StockCountView.ScopeView;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;

/**
 * 실사 (응답 객체 {@code StockCount}, API 명세서 3절).
 *
 * @param approvedBy 차이를 승인한 사람. 차이 없이 끝났으면 null
 * @param adjustmentTransactionId 차이를 반영한 실사 조정 처리
 * @param lines 상세 조회에서만. 목록에서는 null
 * @param reviews 차이 승인 요청(종류마다 가장 최근 것, 최근 것부터). 실사 하나를 돌려주는 응답에만. 목록에는 없다
 * @param bookHidden 세는 동안 장부 수량·차이·시리얼 대조를 숨겼는지(OP2). 실사 담당자와 {@code APPROVE}가 없는 사람에게 숨긴다
 */
public record StockCountResponse(
        UUID id,
        String countNo,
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
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ReviewSummary> reviews,
        boolean bookHidden,
        int version) {}
