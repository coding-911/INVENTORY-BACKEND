package kr.co.unipoint.asset.inventory.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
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
 * 응답 객체 {@code StockTransaction} (API 명세서 3절).
 *
 * @param status {@code POSTED}(확정) 또는 {@code DRAFT}(승인 대기)
 * @param source 업무 기록에서 만든 처리면 그 기록과 이름. 아니면 null
 * @param quantity 줄 수와 늘고 준 수량(목록·상세 모두)
 * @param lines 처리 묶음 하나를 돌려주는 응답(상세·처리)에만 넣는다. 목록에는 없다
 * @param reversedBy 이 묶음의 줄을 취소한 처리. 없으면 빈 목록
 * @param correctedBy 이 묶음을 정정해 다시 기록한 처리. 정정하지 않았으면 null. 정정 때 생긴 취소 묶음에는 처리 묶음 하나를 돌려주는 응답에서만 넣는다
 * @param allocations 이 처리가 소진(출고)·전환(입고·검수)하거나 자동으로 푼(검수 불량·불량 입고·입고 중 잔량 마감, #88·INV-81) 배정. 처리 묶음 하나를 돌려주는 응답에만 넣는다
 * @param reviews 이 묶음의 승인·확인 요청(폐기 승인·발주 외 입고 확인, 종류마다 가장 최근 것, 최근 것부터). 없으면 빈 목록. 처리 묶음 하나를 돌려주는 응답에만 넣는다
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
        TransactionSourceRef source,
        UUID relatedTransactionId,
        UserRef approvedBy,
        OffsetDateTime approvedAt,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt,
        TransactionQuantity quantity,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<LedgerLineResponse> lines,
        List<ReversedBy> reversedBy,
        CorrectedBy correctedBy,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<TransactionAllocationRef> allocations,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ReviewSummary> reviews) {}
