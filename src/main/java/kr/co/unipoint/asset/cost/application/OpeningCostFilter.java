package kr.co.unipoint.asset.cost.application;

/**
 * 초기 재고 단가 목록 조건.
 *
 * @param keyword Item Code·제품명·시리얼 일부
 * @param missing true면 단가가 없는 행만
 */
public record OpeningCostFilter(String keyword, Boolean missing) {}
