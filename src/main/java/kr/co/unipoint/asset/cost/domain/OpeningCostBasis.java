package kr.co.unipoint.asset.cost.domain;

/** 초기 재고 단가의 귀속 기준 (#103): 기준일(기본)·직접 입력. 발주 없이 입고 단가는 입고일로 고정이다(CO4). */
public enum OpeningCostBasis {
    CUTOVER_DATE,
    RECEIPT_DATE,
    MANUAL
}
