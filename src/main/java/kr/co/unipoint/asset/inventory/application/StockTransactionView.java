package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewSummary;
import kr.co.unipoint.asset.inventory.application.Refs.CorrectedBy;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ReversedBy;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionAllocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionQuantity;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionSourceRef;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.domain.TransactionType;

/**
 * 처리 묶음 (응답 객체 {@code StockTransaction}, API 명세서 3절).
 *
 * @param status {@code POSTED}(확정) 또는 {@code DRAFT}(승인 대기)
 * @param source 업무 기록에서 만든 처리면 그 기록. 아니면 null
 * @param quantity 줄 수와 늘고 준 수량
 * @param lines 상세 조회에서만. 목록에서는 null
 * @param reversedBy 이 묶음의 줄을 취소한 처리. 없으면 빈 목록
 * @param correctedBy 이 묶음을 정정해 다시 기록한 처리. 정정하지 않았으면 null. 정정 때 생긴 취소 묶음에는 상세 조회에서만 넣는다
 * @param allocations 이 처리가 소진·전환하거나 자동으로 푼 배정(#88, INV-81). 상세 조회에서만. 목록에서는 null
 * @param reviews 이 묶음의 승인·확인 요청(폐기 승인·발주 외 입고 확인, 종류마다 가장 최근 것). 상세 조회에서만. 목록에서는 null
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
        TransactionSourceRef source,
        UUID relatedTransactionId,
        UserRef approvedBy,
        OffsetDateTime approvedAt,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt,
        TransactionQuantity quantity,
        List<LedgerLineView> lines,
        List<ReversedBy> reversedBy,
        CorrectedBy correctedBy,
        List<TransactionAllocationRef> allocations,
        List<ReviewSummary> reviews) {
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
                quantity,
                value.stream().map(line -> line.withSerial(serials)).toList(),
                reversedBy,
                correctedBy,
                allocations,
                reviews);
    }

    /** 취소·정정한 처리를 붙인다. */
    public StockTransactionView withReversed(List<ReversedBy> value, CorrectedBy corrected) {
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
                quantity,
                lines,
                List.copyOf(value),
                corrected,
                allocations,
                reviews);
    }

    /** 출처 이름을 붙인다. 출처가 없으면 그대로. */
    StockTransactionView withSourceLabel(String value) {
        if (source == null) {
            return this;
        }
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
                source.withLabel(value),
                relatedTransactionId,
                approvedBy,
                approvedAt,
                note,
                createdBy,
                createdAt,
                quantity,
                lines,
                reversedBy,
                correctedBy,
                allocations,
                reviews);
    }

    /** 소진·전환하거나 자동으로 푼 배정을 붙인다. */
    StockTransactionView withAllocations(List<TransactionAllocationRef> value) {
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
                quantity,
                lines,
                reversedBy,
                correctedBy,
                List.copyOf(value),
                reviews);
    }

    /** 승인·확인 요청 결과를 붙인다. */
    StockTransactionView withReviews(List<ReviewSummary> value) {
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
                quantity,
                lines,
                reversedBy,
                correctedBy,
                allocations,
                List.copyOf(value));
    }
}
