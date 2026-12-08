package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ReleasedAllocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.ReversedBy;
import kr.co.unipoint.asset.inventory.application.Refs.SourceRef;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.domain.TransactionType;

/**
 * 처리 묶음 (응답 객체 {@code StockTransaction}, API 명세서 3절).
 *
 * @param status {@code POSTED}(확정) 또는 {@code DRAFT}(승인 대기)
 * @param source 업무 기록에서 만든 처리면 그 기록. 아니면 null
 * @param lines 상세 조회에서만. 목록에서는 null
 * @param reversedBy 이 묶음의 줄을 취소한 처리. 없으면 빈 목록
 * @param releasedAllocations 이 처리가 자동으로 푼 배정(#88, INV-81). 상세 조회에서만. 목록에서는 null
 */
public record StockTransactionView(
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
        List<LedgerLineView> lines,
        List<ReversedBy> reversedBy,
        List<ReleasedAllocationRef> releasedAllocations) {

    /** 줄과 줄의 장비 시리얼을 붙인다. */
    StockTransactionView withLines(List<LedgerLineView> value, Map<UUID, String> serials) {
        return new StockTransactionView(
                id,
                transactionNo,
                transactionType,
                businessDate,
                status,
                reasonCode,
                reason,
                referenceNo,
                counterpartyPartner,
                source,
                relatedTransactionId,
                approvedBy,
                approvedAt,
                note,
                createdBy,
                createdAt,
                value.stream().map(line -> line.withSerial(serials)).toList(),
                reversedBy,
                releasedAllocations);
    }

    /** 자동으로 풀린 배정을 붙인다. */
    StockTransactionView withReleased(List<ReleasedAllocationRef> value) {
        return new StockTransactionView(
                id,
                transactionNo,
                transactionType,
                businessDate,
                status,
                reasonCode,
                reason,
                referenceNo,
                counterpartyPartner,
                source,
                relatedTransactionId,
                approvedBy,
                approvedAt,
                note,
                createdBy,
                createdAt,
                lines,
                reversedBy,
                List.copyOf(value));
    }
}
