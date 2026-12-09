package kr.co.unipoint.asset.product.application;

import java.util.UUID;

/**
 * 구성 묶음 목록 조건 (API 목록 "구성 묶음 목록"). 빈 값은 조건 없음.
 *
 * @param keyword 묶음 코드·이름에 들어 있는 글자
 * @param productId 이 제품이 들어간 묶음
 */
public record BundleFilter(String keyword, UUID productId, Boolean active) {

    public BundleFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
    }
}
