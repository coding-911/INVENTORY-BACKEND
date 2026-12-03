package kr.co.unipoint.asset.product.application;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 제품 변경 이력 한 줄 (응답 객체 {@code ProductChange}, API 명세서 3절).
 *
 * @param fieldName 바꾼 필드의 응답 이름: {@code itemCode}, {@code isActive}
 * @param reason 없으면 null
 */
public record ProductChangeView(
        UUID id,
        String fieldName,
        String oldValue,
        String newValue,
        String reason,
        ChangedBy changedBy,
        OffsetDateTime changedAt) {

    /** 바꾼 사람. 삭제된 계정이어도 이름이 있다. */
    public record ChangedBy(UUID id, String name) {}

    /** 조회 구현이 돌려주는 한 줄. 바꾼 사람 이름은 서비스가 user에 물어 채운다. */
    public record Row(
            UUID id,
            String fieldName,
            String oldValue,
            String newValue,
            String reason,
            UUID changedById,
            OffsetDateTime changedAt) {}
}
