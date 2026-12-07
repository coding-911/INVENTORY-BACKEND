package kr.co.unipoint.asset.allocation.domain;

/** 배정 상태 (테이블 정의서 5.7). 해제·소진된 배정은 지우지 않고 남긴다. */
public enum AllocationStatus {
    ACTIVE,
    RELEASED,
    CONSUMED
}
