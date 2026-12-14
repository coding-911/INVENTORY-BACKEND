package kr.co.unipoint.asset.inventory.web.response;

import java.time.LocalDate;
import java.util.List;

/**
 * 월 마감 목록 응답의 {@code data}: 페이지 목록(API 명세서 1.7)에 기준일·정합성 점검 결과 수를 더한다.
 *
 * @param cutoverDate 기준일. 정하지 않았으면 null이고 {@code items}가 비어 있다
 * @param openIntegrityCount 해결되지 않은 정합성 점검 결과 수. 0보다 크면 어느 달도 마감할 수 없다(INV-78)
 * @param items 기준일이 속한 달부터 이번 달까지, 최근 달부터
 */
public record PeriodClosingListResponse(
        LocalDate cutoverDate,
        long openIntegrityCount,
        List<PeriodClosingSummaryResponse> items,
        int page,
        int size,
        long totalCount) {

    public PeriodClosingListResponse {
        items = List.copyOf(items);
    }
}
