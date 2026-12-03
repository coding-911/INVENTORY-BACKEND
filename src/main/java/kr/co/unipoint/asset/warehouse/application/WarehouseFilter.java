package kr.co.unipoint.asset.warehouse.application;

/**
 * 창고 목록 검색 조건 (API 목록 "창고 목록"). 모두 주지 않으면 조건 없음.
 *
 * @param keyword 창고 코드·이름에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param active 사용 여부. null이면 둘 다
 */
public record WarehouseFilter(String keyword, Boolean active) {

    public WarehouseFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
    }
}
