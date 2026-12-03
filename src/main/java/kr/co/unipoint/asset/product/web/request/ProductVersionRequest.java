package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 제품 삭제·사용 중지·다시 사용 요청 (API 목록 "제품 삭제", "제품 사용 중지", "제품 다시 사용"). 세 동작 모두 본문이 {@code version}뿐이라 함께 쓴다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 */
public record ProductVersionRequest(@NotNull Integer version) {}
