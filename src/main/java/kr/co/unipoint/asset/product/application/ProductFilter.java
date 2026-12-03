package kr.co.unipoint.asset.product.application;

import java.util.List;
import java.util.UUID;

/**
 * 제품 목록 검색 조건 (API 목록 "제품 목록"). 모두 주지 않으면 조건 없음.
 *
 * @param keyword Item Code·제품명·모델명에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param categoryIds 품목군 중 하나. 비었으면 모든 품목군
 * @param active 사용 여부. null이면 둘 다
 * @param serialManaged 시리얼 관리 여부. null이면 둘 다
 */
public record ProductFilter(String keyword, List<UUID> categoryIds, Boolean active, Boolean serialManaged) {

    public ProductFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        categoryIds = categoryIds == null ? List.of() : List.copyOf(categoryIds);
    }
}
