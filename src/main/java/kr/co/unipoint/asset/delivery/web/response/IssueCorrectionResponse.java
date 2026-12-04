package kr.co.unipoint.asset.delivery.web.response;

import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;

/**
 * 창고 출고 정정 응답 (API 목록 "창고 출고 정정").
 *
 * @param reversal 원래 출고를 취소한 묶음(유형 REVERSAL). 원래 납품 회차는 취소된다
 * @param delivery 다시 출고하며 만든 납품 회차
 * @param correction 다시 기록한 출고 묶음({@code relatedTransactionId} = 원래 묶음)
 */
public record IssueCorrectionResponse(
        StockTransactionResponse reversal, DeliveryResponse delivery, StockTransactionResponse correction) {}
