package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 구성 묶음 삭제 요청 (API 목록 "구성 묶음 삭제").
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 */
public record BundleDeleteRequest(@NotNull Integer version) {}
