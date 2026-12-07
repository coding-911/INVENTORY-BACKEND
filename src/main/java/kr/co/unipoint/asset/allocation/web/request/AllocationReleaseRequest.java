package kr.co.unipoint.asset.allocation.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 배정 해제 요청.
 *
 * @param reason 이력에 남는다
 * @param version 배정의 값 (API 명세서 1.6)
 */
public record AllocationReleaseRequest(
        String reason, @NotNull Integer version) {}
