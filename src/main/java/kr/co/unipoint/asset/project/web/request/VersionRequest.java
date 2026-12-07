package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 프로젝트 삭제, 거래 문서 삭제·확정·복구 요청. 본문이 {@code version}뿐이라 함께 쓴다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 */
public record VersionRequest(@NotNull Integer version) {}
