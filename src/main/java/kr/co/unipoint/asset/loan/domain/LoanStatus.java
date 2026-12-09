package kr.co.unipoint.asset.loan.domain;

/** 대차 문서 상태. 정산이 끝나면 SETTLED(⑱-3). */
public enum LoanStatus {
    OPEN,
    SETTLED,
    CANCELLED
}
