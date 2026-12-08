package kr.co.unipoint.asset.delivery.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.delivery.application.DeliverySummary;

/**
 * 납품 현황: 페이지 목록({@code page}는 1부터, API 명세서 1.7)과 매출 문서로 찾을 때의 품목별 진행.
 *
 * @param summary {@code salesDocumentId}로 찾을 때만
 */
public record DeliveryPageResponse(
        List<DeliveryResponse> items,
        int page,
        int size,
        long totalCount,
        @JsonInclude(JsonInclude.Include.NON_NULL) DeliverySummary summary) {

    public DeliveryPageResponse {
        items = List.copyOf(items);
    }

    public static DeliveryPageResponse of(PageResponse<DeliveryResponse> page, DeliverySummary summary) {
        return new DeliveryPageResponse(page.items(), page.page(), page.size(), page.totalCount(), summary);
    }
}
