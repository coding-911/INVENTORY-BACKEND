package kr.co.unipoint.asset.warehouse.domain;

/**
 * 창고 등록·수정에서 받는 항목 (API 목록 "창고 등록", "창고 수정"). 수정에서는 null이 "바꾸지 않음"이다.
 *
 * @param active 등록에서는 보지 않는다(항상 사용 중)
 */
public record WarehouseFields(
        String warehouseCode, String warehouseName, String address, Boolean active, String note) {}
