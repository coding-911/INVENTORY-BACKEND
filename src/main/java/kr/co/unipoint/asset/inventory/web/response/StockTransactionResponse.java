package kr.co.unipoint.asset.inventory.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ReversedBy;
import kr.co.unipoint.asset.inventory.application.Refs.SourceRef;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.domain.TransactionType;

/**
 * 응답 객체 {@code StockTransaction} (API 명세서 3절).
 *
 * @param status {@code POSTED}(확정) 또는 {@code DRAFT}(승인 대기)
 * @param source 업무 기록에서 만든 처리면 그 기록. 아니면 null
 * @param lines 처리 묶음 하나를 돌려주는 응답(상세·처리)에만 넣는다. 목록에는 없다
 * @param reversedBy 이 묶음의 줄을 취소한 처리. 없으면 빈 목록
 */
public record StockTransactionResponse(
        UUID id,
        String transactionNo,
        TransactionType transactionType,
        LocalDate businessDate,
        String status,
        String reasonCode,
        String reason,
        String referenceNo,
        PartnerRef counterpartyPartner,
        SourceRef source,
        UUID relatedTransactionId,
        UserRef approvedBy,
        OffsetDateTime approvedAt,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<LedgerLineResponse> lines,
        List<ReversedBy> reversedBy) {}
