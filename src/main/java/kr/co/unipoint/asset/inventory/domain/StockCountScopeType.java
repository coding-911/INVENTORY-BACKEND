package kr.co.unipoint.asset.inventory.domain;

/** 실사 범위 유형 (테이블 정의서 4.5). 위치로 정하면 범위마다 위치가, 제품으로 정하면 제품이 있어야 한다. 다른 칸은 더 좁힐 때만 쓴다. */
public enum StockCountScopeType {
    LOCATION,
    PRODUCT
}
