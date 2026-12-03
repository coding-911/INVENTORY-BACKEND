package kr.co.unipoint.asset.warehouse.domain;

/** 위치 유형 (테이블 정의서 3.7). 자사 창고 안 위치만 창고에 속하고, 외부 위치는 상대 업체(거래처)를 가리킨다. */
public enum LocationType {
    /** 자사 창고 */
    INTERNAL,
    /** 수리처 */
    REPAIR,
    /** 대여처 */
    LOAN_OUT,
    /** 고객사 현장 */
    CUSTOMER_SITE
}
