package kr.co.unipoint.asset.dashboard.application;

import java.util.List;
import java.util.UUID;

/**
 * 프로젝트 진행표: 제품별 발주·입고·매출·납품·배정과 모자람. 숫자는 확정·완료 문서(삭제 제외)만 보고, 작성 중 문서는 수만 센다. 처리 수는 기준일 이전 처리 +
 * 처리(매출은 반품을 뺀 값, #82).
 *
 * @param draftDocumentCount 작성 중 문서(삭제 제외) 수. 숫자에는 넣지 않는다
 * @param documents 확정·완료 문서별 수량·처리 합(문서일 최신 20건). 프로젝트 상세 문서 표의 "처리 n/m"
 * @param items 제품당 한 줄(Item Code 순). 거래 품목과 활성 배정 중 하나라도 있는 제품
 */
public record ProjectProgressView(
        ProgressProject project, int draftDocumentCount, List<ProgressDocument> documents, List<ProgressItem> items) {

    /** @param stock 스탁 상시 프로젝트인지 */
    public record ProgressProject(UUID id, String projectCode, String projectName, boolean stock) {}

    /**
     * @param quantity 품목 수량 − 잔량 마감 합
     * @param fulfilledQuantity 품목 처리 수(기준일 이전 + 처리) 합
     */
    public record ProgressDocument(UUID id, int quantity, int fulfilledQuantity) {}

    public record ProgressProduct(UUID id, String itemCode, String productName, boolean serialManaged) {}

    /**
     * 매입·선발주.
     *
     * @param ordered 수량 − 잔량 마감
     * @param received 창고 경유 품목의 처리 수(입고)
     * @param direct 직납 품목의 처리 수
     * @param remaining 남은 발주(수량 − 처리 − 마감)
     */
    public record ProgressPurchase(int ordered, int received, int direct, int remaining) {}

    /**
     * 매출.
     *
     * @param ordered 수량 − 잔량 마감
     * @param delivered 모든 경로의 처리 수(반품 차감)
     * @param directDelivered 직납 품목의 처리 수(차입 직납 포함)
     * @param remaining 남은 납품
     * @param directRemaining 그중 직납 품목
     */
    public record ProgressSales(int ordered, int delivered, int directDelivered, int remaining, int directRemaining) {}

    /** 이 프로젝트의 활성 배정 남은 수량(수량 − 소진) 합, 출처별. 전환된 앞 배정은 끝난 상태라 겹치지 않는다. */
    public record ProgressAllocation(int stock, int received, int planned) {}

    /**
     * @param shortage 모자란 수량(0 이상). 창고 경유 = 남은 납품(직납 제외) − 활성 배정 합, 직납 = 남은 직납 − 남은 직납 발주(이 프로젝트 문서만). 둘 다 0 아래면 0으로 본다
     * @param state 확인 칸
     */
    public record ProgressItem(
            ProgressProduct product,
            ProgressPurchase purchase,
            ProgressSales sales,
            ProgressAllocation allocation,
            int shortage,
            ProgressState state) {

        /**
         * 모자람과 확인 상태를 계산한다.
         *
         * @param purchaseDirectRemaining 직납 발주 품목의 남은 수량
         */
        public static ProgressItem of(
                ProgressProduct product,
                ProgressPurchase purchase,
                ProgressSales sales,
                ProgressAllocation allocation,
                int purchaseDirectRemaining) {
            int allocated = allocation.stock() + allocation.received() + allocation.planned();
            int warehouse = Math.max(0, sales.remaining() - sales.directRemaining() - allocated);
            int direct = Math.max(0, sales.directRemaining() - purchaseDirectRemaining);
            int shortage = warehouse + direct;
            return new ProgressItem(
                    product, purchase, sales, allocation, shortage, ProgressState.of(purchase, sales, shortage));
        }
    }

    /** 진행표 확인 칸. 위에서부터 먼저 맞는 것. */
    public enum ProgressState {
        /** 매출이 없다 */
        NO_SALES,
        /** 모자람이 있다 */
        SHORT,
        /** 납품은 끝났고 발주 잔량이 남았다 */
        PURCHASE_LEFT,
        /** 납품·발주 잔량이 모두 없다 */
        DONE,
        /** 그 밖 */
        IN_PROGRESS;

        static ProgressState of(ProgressPurchase purchase, ProgressSales sales, int shortage) {
            if (sales.ordered() == 0) {
                return NO_SALES;
            }
            if (shortage > 0) {
                return SHORT;
            }
            if (sales.remaining() == 0) {
                return purchase.remaining() > 0 ? PURCHASE_LEFT : DONE;
            }
            return IN_PROGRESS;
        }
    }
}
