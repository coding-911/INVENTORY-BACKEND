package kr.co.unipoint.asset.dashboard.web.response;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressState;

/**
 * 프로젝트 진행표 응답 {@code ProjectProgress} (API 명세서 3절). 확정·완료 문서(삭제 제외)와 이 프로젝트의 활성 배정만 센다. 금액은 없다.
 *
 * @param draftDocumentCount 작성 중 문서 수. 숫자에는 넣지 않았다
 * @param documents 확정·완료 문서별 수량·처리 합(문서일 최신 20건)
 * @param items 제품당 한 줄(Item Code 순). 문서 없이 배정만 있는 제품도 나온다
 */
public record ProjectProgressResponse(
        ProgressProject project, int draftDocumentCount, List<ProgressDocument> documents, List<ProgressItem> items) {

    public record ProgressProject(UUID id, String projectCode, String projectName, boolean isStock) {}

    /**
     * @param quantity 품목 수량 − 잔량 마감 합
     * @param fulfilledQuantity 처리 수(기준일 이전 + 처리) 합
     */
    public record ProgressDocument(UUID id, int quantity, int fulfilledQuantity) {}

    public record ProgressProduct(UUID id, String itemCode, String productName, boolean serialManaged) {}

    /**
     * 매입·선발주 문서.
     *
     * @param ordered 수량 − 잔량 마감
     * @param received 창고 경유 품목의 처리 수
     * @param direct 직납 품목의 처리 수
     * @param remaining 남은 발주
     */
    public record ProgressPurchase(int ordered, int received, int direct, int remaining) {}

    /**
     * 매출 문서.
     *
     * @param ordered 수량 − 잔량 마감
     * @param delivered 모든 경로의 처리 수(반품 차감)
     * @param directDelivered 직납 품목의 처리 수(차입 직납 포함)
     * @param remaining 남은 납품
     * @param directRemaining 그중 직납 품목
     */
    public record ProgressSales(int ordered, int delivered, int directDelivered, int remaining, int directRemaining) {}

    /** 활성 배정의 남은 수량 합, 출처별(보유·검수 대기·발주 예정). */
    public record ProgressAllocation(int stock, int received, int planned) {}

    /**
     * @param shortage max(0, 남은 납품 − 남은 직납 − 배정 합) + max(0, 남은 직납 − 남은 직납 발주). 직납 발주는 이 프로젝트 것만 센다
     * @param state {@code NO_SALES}(매출 없음) → {@code SHORT}(모자람) → {@code PURCHASE_LEFT}(납품 끝, 발주 잔량 있음) →
     *     {@code DONE}(둘 다 끝) → {@code IN_PROGRESS} 순으로 먼저 맞는 것
     */
    public record ProgressItem(
            ProgressProduct product,
            ProgressPurchase purchase,
            ProgressSales sales,
            ProgressAllocation allocation,
            int shortage,
            ProgressState state) {}
}
