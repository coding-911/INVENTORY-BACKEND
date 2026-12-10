package kr.co.unipoint.asset.allocation.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationStatus;

/**
 * 배정 목록 조건. 모두 선택.
 *
 * @param status 비면 활성만
 */
public record AllocationFilter(
        UUID projectId,
        UUID loanDocumentId,
        UUID productId,
        AllocationSource sourceType,
        List<AllocationStatus> status,
        UUID equipmentId) {

    public AllocationFilter {
        status = status == null || status.isEmpty() ? List.of(AllocationStatus.ACTIVE) : List.copyOf(status);
    }
}
