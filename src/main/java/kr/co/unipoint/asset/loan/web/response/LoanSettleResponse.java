package kr.co.unipoint.asset.loan.web.response;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;

/**
 * 대차 정산 결과.
 *
 * @param settlementIds 만든 정산 기록(대차 상세 {@code settlements}의 id)
 * @param transaction 재고가 움직였으면 그 처리 묶음, 이미 내보낸 것의 전환뿐이거나 승인 대기면 null
 * @param reviewRequestId 동급 모델이라 승인을 요청했으면 그 요청(정산 기록은 승인 대기), 아니면 null
 */
public record LoanSettleResponse(
        List<UUID> settlementIds, StockTransactionResponse transaction, UUID reviewRequestId) {}
