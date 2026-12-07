package kr.co.unipoint.asset.inventory.web.response;

import java.util.UUID;

/**
 * 실사 제출 응답.
 *
 * @param stockCount 제출한 실사. 차이가 없으면 끝남(APPROVED), 있으면 승인 대기(REVIEW)
 * @param reviewRequestId 차이가 있어 만든 승인 요청. 차이가 없으면 null
 */
public record StockCountSubmitResponse(StockCountResponse stockCount, UUID reviewRequestId) {}
