package kr.co.unipoint.asset.product.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 응답 객체 {@code ProductChange} (API 명세서 3절).
 *
 * @param fieldName 바꾼 필드: {@code itemCode}, {@code isActive}
 * @param reason 없으면 null
 */
public record ProductChangeResponse(
        UUID id,
        String fieldName,
        String oldValue,
        String newValue,
        String reason,
        ChangedBy changedBy,
        OffsetDateTime changedAt) {

    /** 바꾼 사람. */
    public record ChangedBy(UUID id, String name) {}
}
