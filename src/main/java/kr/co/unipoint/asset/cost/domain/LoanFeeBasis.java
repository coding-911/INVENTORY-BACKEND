package kr.co.unipoint.asset.cost.domain;

/** 대여료의 귀속 기준 (#103): 마지막 정산일(기본, 정산 전에는 귀속월 없음)·대차 기한·직접 입력. */
public enum LoanFeeBasis {
    SETTLED_DATE,
    DUE_DATE,
    MANUAL
}
