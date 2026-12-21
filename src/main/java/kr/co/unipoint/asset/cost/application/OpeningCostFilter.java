package kr.co.unipoint.asset.cost.application;

import java.util.UUID;

/**
 * 초기 재고·발주 없이 입고 단가 목록 조건.
 *
 * @param keyword Item Code·제품명·시리얼 일부
 * @param missing true면 단가가 없는 행만
 * @param transactionId 이 처리 묶음의 행만
 */
public record OpeningCostFilter(String keyword, Boolean missing, UUID transactionId) {}
