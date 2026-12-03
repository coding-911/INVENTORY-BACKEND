package kr.co.unipoint.asset.warehouse.application;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.LocationType;

/**
 * 위치 하나 (응답 객체 {@code Location}, API 명세서 3절).
 *
 * @param warehouse 자사 창고 위치만. 외부 위치는 null
 * @param partner 외부 위치의 상대 업체. 자사 창고 위치는 null
 * @param hasHistory 원장·현재 재고·실사·장비 중 하나라도 이 위치를 가리킴(API 목록 "위치 수정")
 * @param updatedAt 고친 적이 없으면 null
 */
public record LocationView(
        UUID id,
        String locationCode,
        String locationName,
        LocationType locationType,
        WarehouseRef warehouse,
        PartnerRef partner,
        String zone,
        String rack,
        String shelf,
        boolean active,
        boolean hasHistory,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {

    /** 상대 업체 이름과 이력 여부를 채운다(다른 모듈에 물어 얻는 값). */
    LocationView with(String partnerName, boolean history) {
        return new LocationView(
                id,
                locationCode,
                locationName,
                locationType,
                warehouse,
                partner == null ? null : new PartnerRef(partner.id(), partnerName),
                zone,
                rack,
                shelf,
                active,
                history,
                note,
                createdAt,
                updatedAt,
                version);
    }

    public record WarehouseRef(UUID id, String warehouseCode, String warehouseName) {}

    public record PartnerRef(UUID id, String partnerName) {}
}
