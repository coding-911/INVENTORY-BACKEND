package kr.co.unipoint.asset.allocation.domain;

/**
 * 배정 이력 동작 (테이블 정의서 5.7). 이력 수량: 배정 = 배정한 수량, 변경 = 늘거나 준 수량(줄면 음수), 해제 = 풀린 수량, 소진 = 출고로 쓴 수량, 전환 = 출처가 바뀐
 * 수량.
 */
public enum AllocationAction {
    ALLOCATE,
    CHANGE,
    RELEASE,
    CONSUME,
    CONVERT
}
