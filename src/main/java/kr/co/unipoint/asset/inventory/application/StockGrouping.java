package kr.co.unipoint.asset.inventory.application;

/** 재고 목록을 묶는 방법. */
public enum StockGrouping {
    /** 재고 키마다 한 줄 */
    NONE,
    /** 제품마다 한 줄. 상태별 수량·배정 수량·배정 가능 수량을 준다 */
    PRODUCT,
    /** 위치마다 한 줄. 상태별 수량을 준다 */
    LOCATION
}
