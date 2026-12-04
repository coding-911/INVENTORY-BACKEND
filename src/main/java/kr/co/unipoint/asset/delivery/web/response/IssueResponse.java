package kr.co.unipoint.asset.delivery.web.response;

import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;

/** 창고 출고 응답 (API 목록 "창고 출고"): 만든 납품 회차와 ISSUE 처리 묶음(줄 포함). */
public record IssueResponse(DeliveryResponse delivery, StockTransactionResponse transaction) {}
