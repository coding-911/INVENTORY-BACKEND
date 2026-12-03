package kr.co.unipoint.asset.inventory.domain;

/** 처리 유형 (재고 원장 처리 규칙 2절, 테이블 정의서 4.1). */
public enum TransactionType {
    OPENING,
    RECEIPT,
    UNPLANNED_RECEIPT,
    ISSUE,
    TRANSFER,
    ADJUSTMENT,
    CUSTOMER_RETURN,
    INSPECTION_RESULT,
    SUPPLIER_RETURN,
    REPAIR_OUT,
    REPAIR_IN,
    EXCHANGE,
    DISPOSAL,
    LOAN_IN_RECEIPT,
    LOAN_IN_REPAY,
    LOAN_IN_RETURN,
    TEMP_INSTALL,
    LOAN_OUT_ISSUE,
    LOAN_OUT_RETURN,
    LOAN_OUT_SETTLE,
    OWNERSHIP_TRANSFER,
    REVERSAL,
    CORRECTION
}
