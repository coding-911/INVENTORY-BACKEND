package kr.co.unipoint.asset.allocation.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * 배정을 다른 프로젝트·차입 상환으로 옮기기 요청.
 *
 * @param projectId 옮길 프로젝트(진행 중, 스탁 제외). 차입 문서와 둘 중 하나만
 * @param loanDocumentId 옮길 차입 문서(① 방식, 진행 중). 자사 소유 배정만
 * @param quantity 옮길 수량. 비우면 남은 전부
 * @param reason 두 배정의 이력에 남는다
 * @param version 원래 배정의 값 (API 명세서 1.6)
 */
public record AllocationMoveRequest(
        UUID projectId,
        UUID loanDocumentId,
        @Positive Integer quantity,
        String reason,
        @NotNull Integer version) {}
