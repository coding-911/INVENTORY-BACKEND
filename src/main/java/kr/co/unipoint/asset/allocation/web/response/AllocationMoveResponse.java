package kr.co.unipoint.asset.allocation.web.response;

/**
 * 배정 옮기기 결과.
 *
 * @param from 줄어들거나 해제된 원래 배정
 * @param to 새로 만든 배정
 */
public record AllocationMoveResponse(AllocationResponse from, AllocationResponse to) {}
