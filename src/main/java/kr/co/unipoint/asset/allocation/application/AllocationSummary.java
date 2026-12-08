package kr.co.unipoint.asset.allocation.application;

/**
 * 배정 목록 합계: 목록 조건(상태 빼고)에 맞는 활성 배정의 남은 수량을 출처마다 합친다(API 목록 "배정 목록").
 *
 * @param stockQuantity 보유 재고 배정
 * @param receivedQuantity 검수 대기 배정
 * @param plannedQuantity 발주 예정 배정
 */
public record AllocationSummary(long stockQuantity, long receivedQuantity, long plannedQuantity) {}
