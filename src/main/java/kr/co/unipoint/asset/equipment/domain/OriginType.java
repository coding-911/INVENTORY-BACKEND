package kr.co.unipoint.asset.equipment.domain;

/**
 * 장비를 만든 경로. LEDGER = 입고·초기 재고 등 원장 처리, PRE_CUTOVER_DELIVERY = 기준일 이전 납품 장비 등록(확정 사항 #50), DIRECT_DELIVERY = 현장
 * 직납(WH-08).
 */
public enum OriginType {
    LEDGER,
    PRE_CUTOVER_DELIVERY,
    DIRECT_DELIVERY
}
