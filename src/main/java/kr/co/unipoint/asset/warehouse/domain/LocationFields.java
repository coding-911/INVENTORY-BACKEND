package kr.co.unipoint.asset.warehouse.domain;

import java.util.UUID;

/**
 * 위치 등록·수정에서 받는 항목 (API 목록 "위치 등록", "위치 수정"). 수정에서는 null이 "바꾸지 않음"이다.
 *
 * @param locationType 등록에서 null이면 INTERNAL
 * @param warehouseId INTERNAL일 때만
 * @param partnerId 외부 위치(INTERNAL이 아닐 때)만
 * @param active 등록에서는 보지 않는다(항상 사용 중)
 */
public record LocationFields(
        String locationCode,
        String locationName,
        LocationType locationType,
        UUID warehouseId,
        UUID partnerId,
        String zone,
        String rack,
        String shelf,
        Boolean active,
        String note) {}
