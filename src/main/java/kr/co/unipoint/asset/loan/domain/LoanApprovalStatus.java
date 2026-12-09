package kr.co.unipoint.asset.loan.domain;

/**
 * 대여 승인 상태(INV-41). 차입과 기준일 전 대차는 승인이 없다(null). REQUIRED는 승인 요청이 없는 상태(삭제로 대기 요청을 닫음)라 다시 요청해야 한다.
 */
public enum LoanApprovalStatus {
    REQUIRED,
    PENDING,
    APPROVED,
    REJECTED
}
