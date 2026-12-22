package kr.co.unipoint.asset.warehouse.application;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 창고 하나 (응답 객체 {@code Warehouse}, API 명세서 3절).
 *
 * @param updatedAt 고친 적이 없으면 null
 * @param hasLocations 지우지 않은 위치가 있음. true면 지울 수 없다
 */
public record WarehouseView(
        UUID id,
        String warehouseCode,
        String warehouseName,
        String address,
        boolean active,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version,
        boolean hasLocations) {}
