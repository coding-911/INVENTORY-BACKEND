package kr.co.unipoint.asset.loan.domain;

/** 대차 정산 기록 상태 (테이블 정의서 5.9 loan_settlements). 동급 모델 승인 대기·반려는 ⑱-3b에서 쓴다. */
public enum SettlementStatus {
    PENDING_APPROVAL,
    POSTED,
    REJECTED,
    /** 요청자가 승인 요청을 거뒀다. */
    WITHDRAWN,
    CANCELLED
}
