package kr.co.unipoint.asset.warehouse.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.LocationType;

/**
 * 응답 객체 {@code Location} (API 명세서 3절).
 *
 * @param warehouse 자사 창고 위치만. 외부 위치는 null
 * @param partner 외부 위치의 상대 업체. 자사 창고 위치는 null
 * @param hasHistory 원장·현재 재고·실사·장비 중 하나라도 이 위치를 가리킴. true면 지울 수 없고 유형·창고·상대 업체를 바꿀 수 없다
 * @param updatedAt 고친 적이 없으면 null
 */
public record LocationResponse(
        UUID id,
        String locationCode,
        String locationName,
        LocationType locationType,
        WarehouseRef warehouse,
        PartnerRef partner,
        String zone,
        String rack,
        String shelf,
        boolean isActive,
        boolean hasHistory,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {

    public record WarehouseRef(UUID id, String warehouseCode, String warehouseName) {}

    public record PartnerRef(UUID id, String partnerName) {}
}
