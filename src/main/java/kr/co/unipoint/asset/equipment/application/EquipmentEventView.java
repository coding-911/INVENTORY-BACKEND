package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.application.EquipmentView.LocationRef;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;

/**
 * 장비 이력 (응답 객체 {@code EquipmentEvent}, API 명세서 3절).
 *
 * @param eventType 처리 유형(예: {@code OPENING}, {@code TRANSFER}) 또는 원장 없는 이력 유형
 * @param source 업무 기록에서 생긴 이력이면 그 기록. 아니면 null
 * @param ledgerEntryId 원장 처리에서 생긴 이력이면 그 원장 줄
 */
public record EquipmentEventView(
        UUID id,
        String eventType,
        LocalDate businessDate,
        EquipmentStatus fromStatus,
        EquipmentStatus toStatus,
        LocationRef fromLocation,
        LocationRef toLocation,
        String oldValue,
        String newValue,
        SourceRef source,
        UUID ledgerEntryId,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt) {

    public record SourceRef(String type, UUID id) {}

    public record UserRef(UUID id, String name) {}
}
