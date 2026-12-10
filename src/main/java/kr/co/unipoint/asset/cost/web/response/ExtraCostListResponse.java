package kr.co.unipoint.asset.cost.web.response;

import java.util.List;

/**
 * 부대비용 목록의 {@code data}: 페이지 목록(API 명세서 1.7)에 합계를 더한다.
 *
 * @param totalKrw 조건에 맞는 비용 전체(모든 페이지)의 원화 합계
 */
public record ExtraCostListResponse(
        List<ExtraCostResponse> items, int page, int size, long totalCount, String totalKrw) {}
