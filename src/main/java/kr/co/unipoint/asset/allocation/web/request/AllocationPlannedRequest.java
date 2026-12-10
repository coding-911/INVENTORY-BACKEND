package kr.co.unipoint.asset.allocation.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * 발주 예정 물량 배정 요청 (#88).
 *
 * @param projectId 진행 중인 프로젝트(스탁 제외). 차입 문서와 둘 중 하나만
 * @param loanDocumentId 차입 상환 배정이면 ① 방식의 진행 중인 차입 문서
 * @param sourceTradeLineId 확정 매입·선발주 문서의 창고 경유 품목
 */
public record AllocationPlannedRequest(
        UUID projectId,
        UUID loanDocumentId,
        @NotNull UUID sourceTradeLineId,
        @NotNull @Positive Integer quantity,
        String note) {}
