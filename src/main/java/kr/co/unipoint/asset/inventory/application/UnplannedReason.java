package kr.co.unipoint.asset.inventory.application;

/**
 * 발주 외 입고 사유 코드 (처리 묶음 {@code reason_code}, 기능별 가이드 C4, 재고 원장 처리 규칙 #8·#12·#52).
 *
 * <ul>
 *   <li>{@code OVER_RECEIPT}: 발주보다 많이 왔거나 잔량 마감 뒤 도착
 *   <li>{@code MIS_SHIPMENT}: 다른 물건이 옴(오배송·공급사 착오)
 *   <li>{@code FREE_REPLACEMENT}: 무상 교체품
 *   <li>{@code SAMPLE}: 샘플
 *   <li>{@code PRE_CUTOVER_RETURN}: 기준일 이전 납품분(시리얼 없는 제품) 반품
 *   <li>{@code OTHER}: 그 밖
 * </ul>
 */
public enum UnplannedReason {
    OVER_RECEIPT,
    MIS_SHIPMENT,
    FREE_REPLACEMENT,
    SAMPLE,
    PRE_CUTOVER_RETURN,
    OTHER
}
