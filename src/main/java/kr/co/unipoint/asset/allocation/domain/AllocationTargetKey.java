package kr.co.unipoint.asset.allocation.domain;

import java.util.UUID;

/**
 * 배정 대상: 프로젝트, 또는 차입 상환(①로 갚을 차입 문서, #89). 둘 중 하나만 있다(DB {@code ck_allocations_4}).
 *
 * @param projectId 프로젝트 배정이면 그 프로젝트
 * @param loanDocumentId 차입 상환 배정이면 그 차입 문서
 */
public record AllocationTargetKey(AllocationTarget type, UUID projectId, UUID loanDocumentId) {

    public static AllocationTargetKey project(UUID projectId) {
        return new AllocationTargetKey(AllocationTarget.PROJECT, projectId, null);
    }

    public static AllocationTargetKey loanRepay(UUID loanDocumentId) {
        return new AllocationTargetKey(AllocationTarget.LOAN_REPAY, null, loanDocumentId);
    }
}
