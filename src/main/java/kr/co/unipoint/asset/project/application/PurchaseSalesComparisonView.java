package kr.co.unipoint.asset.project.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.ProductRef;
import kr.co.unipoint.asset.project.application.Refs.TradeDocumentRef;

/**
 * 프로젝트의 매입·매출 비교 (API 목록 "매입·매출 비교", PRJ-04). 매입 쪽은 매입·선발주 문서다. 취소·삭제된 문서와 뺀 줄은 넣지 않는다. 수량은 잔량 마감한
 * 수량을 뺀 값이다(더 오지 않을 수량은 비교하지 않는다).
 *
 * @param items Item Code 순
 */
public record PurchaseSalesComparisonView(List<ComparisonItem> items) {

    /**
     * 제품 하나의 비교.
     *
     * @param unsoldQuantity 매입 − 매출이 양수면 그 값, 아니면 0
     * @param shortQuantity 매출 − 매입이 양수면 그 값, 아니면 0
     * @param purchaseLines 문서번호·줄 번호 순
     */
    public record ComparisonItem(
            ProductRef product,
            int purchaseQuantity,
            int salesQuantity,
            int unsoldQuantity,
            int shortQuantity,
            ComparisonResult result,
            List<ComparisonLine> purchaseLines,
            List<ComparisonLine> salesLines) {}

    /** @param quantity 잔량 마감한 수량을 뺀 값 */
    public record ComparisonLine(UUID id, int lineNo, TradeDocumentRef document, int quantity) {}

    public enum ComparisonResult {
        MATCH,
        QUANTITY_DIFF,
        PURCHASE_ONLY,
        SALES_ONLY
    }
}
