package kr.co.unipoint.asset.product.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 응답 객체 {@code Product} (API 명세서 3절).
 *
 * @param hasHistory 처리 이력이 있는지. 삭제·Item Code 변경·시리얼 관리 변경 가능 여부를 화면이 미리 알기 위함
 * @param updatedAt 고친 적이 없으면 null
 */
public record ProductResponse(
        UUID id,
        String itemCode,
        String productName,
        String modelName,
        Category category,
        String manufacturer,
        String componentRole,
        String specification,
        String unit,
        boolean serialManaged,
        boolean isActive,
        boolean hasHistory,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {

    /** 제품의 품목군. */
    public record Category(UUID id, String code, String name) {}
}
