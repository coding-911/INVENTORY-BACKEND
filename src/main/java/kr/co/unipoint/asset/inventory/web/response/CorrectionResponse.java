package kr.co.unipoint.asset.inventory.web.response;

/**
 * 처리 정정 응답 (API 목록 "… 정정").
 *
 * @param reversal 원래 묶음의 남은 줄을 취소한 묶음(유형 REVERSAL)
 * @param correction 다시 기록한 묶음(원래 유형, {@code relatedTransactionId} = 원래 묶음)
 */
public record CorrectionResponse(StockTransactionResponse reversal, StockTransactionResponse correction) {}
