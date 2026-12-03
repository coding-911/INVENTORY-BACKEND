package kr.co.unipoint.asset.product.application;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 제품 한 건 (응답 객체 {@code Product}, API 명세서 3절).
 *
 * @param hasHistory 처리 이력이 있는지. 조회 구현은 false로 채우고 서비스가 {@link #withHasHistory}로 채운다
 * @param updatedAt 고친 적이 없으면 null
 */
public record ProductView(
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
        boolean active,
        boolean hasHistory,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {

    /** 제품의 품목군. */
    public record Category(UUID id, String code, String name) {}

    public ProductView withHasHistory(boolean value) {
        return new ProductView(
                id,
                itemCode,
                productName,
                modelName,
                category,
                manufacturer,
                componentRole,
                specification,
                unit,
                serialManaged,
                active,
                value,
                note,
                createdAt,
                updatedAt,
                version);
    }
}
