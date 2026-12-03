package kr.co.unipoint.asset.product.api;

/**
 * 제품 사용 중지를 막는 남은 양 (API 목록 "제품 사용 중지", INV-71). 모두 0이어야 사용 중지할 수 있고, 아니면 400 {@code PRODUCT_IN_USE}의
 * {@code details}로 그대로 보낸다.
 *
 * @param stockQuantity 모든 위치·상태·소유의 현재 재고 합계
 * @param openDocumentLines 작성 중·확정 거래 문서의 이 제품 품목 수
 * @param activeAllocations 활성 배정 수
 * @param openLoanQuantity 대차 잔량 합계
 */
public record ProductOpenUsage(
        long stockQuantity, long openDocumentLines, long activeAllocations, long openLoanQuantity) {

    public static final ProductOpenUsage NONE = new ProductOpenUsage(0, 0, 0, 0);

    public ProductOpenUsage plus(ProductOpenUsage other) {
        return new ProductOpenUsage(
                stockQuantity + other.stockQuantity,
                openDocumentLines + other.openDocumentLines,
                activeAllocations + other.activeAllocations,
                openLoanQuantity + other.openLoanQuantity);
    }
}
