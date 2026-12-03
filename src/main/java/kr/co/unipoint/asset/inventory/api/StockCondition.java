package kr.co.unipoint.asset.inventory.api;

/** 재고 상태 (테이블 정의서 4.2). 재고 키의 한 부분이다. */
public enum StockCondition {
    /** 정상 */
    AVAILABLE,
    /** 검수 대기 */
    INSPECTION,
    /** 불량 */
    DEFECTIVE,
    /** 수리 중 (수리처 위치) */
    IN_REPAIR
}
