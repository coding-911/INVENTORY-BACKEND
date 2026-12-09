package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 대차 문서 삭제·복구 요청.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 */
public record VersionRequest(@NotNull Integer version) {}
