package kr.co.unipoint.asset.project.web.response;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView.ComparisonResult;
import kr.co.unipoint.asset.project.application.Refs.ProductRef;
import kr.co.unipoint.asset.project.application.Refs.TradeDocumentRef;

/**
 * 매입·매출 비교 응답 (API 목록 "매입·매출 비교"). 수량은 잔량 마감한 수량을 뺀 값이다.
 *
 * @param items Item Code 순
 */
public record PurchaseSalesComparisonResponse(List<ComparisonItemResponse> items) {

    /**
     * @param unsoldQuantity 매입 − 매출이 양수면 그 값, 아니면 0
     * @param shortQuantity 매출 − 매입이 양수면 그 값, 아니면 0
     * @param result MATCH(같음)·QUANTITY_DIFF(수량 다름)·PURCHASE_ONLY(매입에만)·SALES_ONLY(매출에만)
     */
    public record ComparisonItemResponse(
            ProductRef product,
            int purchaseQuantity,
            int salesQuantity,
            int unsoldQuantity,
            int shortQuantity,
            ComparisonResult result,
            List<ComparisonLineResponse> purchaseLines,
            List<ComparisonLineResponse> salesLines) {}

    public record ComparisonLineResponse(UUID id, int lineNo, TradeDocumentRef document, int quantity) {}
}
