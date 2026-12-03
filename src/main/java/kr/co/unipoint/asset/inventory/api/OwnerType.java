package kr.co.unipoint.asset.inventory.api;

/** 소유 구분 (테이블 정의서 4.2). 타사 소유면 소유 업체(거래처)가 있다. */
public enum OwnerType {
    /** 자사 */
    OWN,
    /** 타사 */
    THIRD_PARTY
}
