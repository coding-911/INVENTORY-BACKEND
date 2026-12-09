package kr.co.unipoint.asset.inventory.web.response;

import java.util.UUID;

/**
 * 폐기 요청 응답.
 *
 * @param transaction 만든 처리 묶음(유형 DISPOSAL, 상태 DRAFT, 줄은 요청 줄)
 * @param reviewRequestId 같이 만든 승인 요청. {@code APPROVE} 권한자가 대기함에서 승인·반려한다
 */
public record DisposalResponse(StockTransactionResponse transaction, UUID reviewRequestId) {}
