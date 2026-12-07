package kr.co.unipoint.asset.allocation.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * 배정을 다른 프로젝트로 옮기기 요청.
 *
 * @param projectId 옮길 프로젝트(진행 중, 스탁 제외)
 * @param quantity 옮길 수량. 비우면 남은 전부
 * @param reason 두 배정의 이력에 남는다
 * @param version 원래 배정의 값 (API 명세서 1.6)
 */
public record AllocationMoveRequest(
        @NotNull UUID projectId,
        @Positive Integer quantity,
        String reason,
        @NotNull Integer version) {}
