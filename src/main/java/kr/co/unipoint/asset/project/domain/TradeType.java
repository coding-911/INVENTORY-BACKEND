package kr.co.unipoint.asset.project.domain;

/** 거래 구분: 매입(발주서)·매출·선발주 (테이블 정의서 5.4). 사용자가 고르고 바뀌지 않는다(PRJ-02). */
public enum TradeType {
    PURCHASE,
    SALES,
    PRE_ORDER
}
