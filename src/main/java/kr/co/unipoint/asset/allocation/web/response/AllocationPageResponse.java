package kr.co.unipoint.asset.allocation.web.response;

import java.util.List;
import kr.co.unipoint.asset.allocation.application.AllocationSummary;
import kr.co.unipoint.asset.common.api.PageResponse;

/**
 * 배정 목록: 페이지 목록({@code page}는 1부터, API 명세서 1.7)과 합계.
 *
 * @param summary 목록 조건(상태 빼고)에 맞는 활성 배정의 남은 수량을 출처마다 합친 것
 */
public record AllocationPageResponse(
        List<AllocationResponse> items, int page, int size, long totalCount, AllocationSummary summary) {

    public AllocationPageResponse {
        items = List.copyOf(items);
    }

    public static AllocationPageResponse of(PageResponse<AllocationResponse> page, AllocationSummary summary) {
        return new AllocationPageResponse(page.items(), page.page(), page.size(), page.totalCount(), summary);
    }
}
