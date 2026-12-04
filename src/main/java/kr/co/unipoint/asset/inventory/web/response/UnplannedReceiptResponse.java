package kr.co.unipoint.asset.inventory.web.response;

import java.util.UUID;

/**
 * 발주 없이 입고 응답.
 *
 * @param transaction 만든 처리 묶음(유형 UNPLANNED_RECEIPT)
 * @param reviewRequestId 같이 만든 확인 요청. {@code APPROVE} 권한자가 대기함에서 확인한다
 */
public record UnplannedReceiptResponse(StockTransactionResponse transaction, UUID reviewRequestId) {}
