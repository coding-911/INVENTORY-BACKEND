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
     * 그 유형의 위치·재고 상태에 있는 장비의 상태 (점검 쿼리 C12). 대여처는 대여 중, 고객사 현장은 임시 설치이고, 자사 창고·수리처는 재고 상태를 따른다.
     *
     * @param locationType 위치 유형({@code INTERNAL}·{@code REPAIR}·{@code LOAN_OUT}·{@code CUSTOMER_SITE})
     */
    public static EquipmentStatus at(String locationType, StockCondition condition) {
        return switch (locationType) {
            case "LOAN_OUT" -> LOANED_OUT;
            case "CUSTOMER_SITE" -> TEMP_INSTALLED;
            default -> inStock(condition);
        };
    }

    /** 자사 창고·수리처 위치의 재고 상태에 맞는 장비 상태 (점검 쿼리 C12). */
    public static EquipmentStatus inStock(StockCondition condition) {
        return switch (condition) {
            case AVAILABLE -> IN_STOCK;
            case INSPECTION -> INSPECTION;
            case DEFECTIVE -> DEFECTIVE;
            case IN_REPAIR -> IN_REPAIR;
        };
    }
}
