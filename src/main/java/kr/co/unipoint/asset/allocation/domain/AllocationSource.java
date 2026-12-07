package kr.co.unipoint.asset.allocation.domain;

/** 배정 출처 (테이블 정의서 5.7): 보유 재고, 검수 대기(입고 때 자동 전환, #88), 발주 예정 물량. */
public enum AllocationSource {
    STOCK,
    RECEIVED,
    PLANNED
}
