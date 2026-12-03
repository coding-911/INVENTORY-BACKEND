package kr.co.unipoint.asset.equipment.domain;

import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 장비 상태 (테이블 정의서 5.1 상태 목록). 전이 규칙은 재고 원장 처리 규칙 6절. */
public enum EquipmentStatus {
    IN_STOCK,
    INSPECTION,
    DEFECTIVE,
    IN_REPAIR,
    ISSUED,
    DELIVERED,
    TEMP_INSTALLED,
    LOANED_OUT,
    LOST,
    REPLACED,
    DISPOSED,
    RETURNED_TO_SUPPLIER,
    TRANSFERRED_OUT,
    RECEIPT_CANCELLED;

    /**
     * 자사 창고·수리처 위치의 재고 상태에 맞는 장비 상태 (점검 쿼리 C12). 대여처·고객사 현장 위치(LOANED_OUT·TEMP_INSTALLED)는 대차·임시 설치 기능에서
     * 더한다.
     */
    public static EquipmentStatus inStock(StockCondition condition) {
        return switch (condition) {
            case AVAILABLE -> IN_STOCK;
            case INSPECTION -> INSPECTION;
            case DEFECTIVE -> DEFECTIVE;
            case IN_REPAIR -> IN_REPAIR;
        };
    }
}
