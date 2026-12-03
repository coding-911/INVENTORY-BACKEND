package kr.co.unipoint.asset.equipment.web.response;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView.SourceRef;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView.UserRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.LocationRef;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;

/**
 * 응답 객체 {@code EquipmentEvent} (API 명세서 3절).
 *
 * @param eventType 처리 유형(예: {@code OPENING}, {@code TRANSFER}) 또는 원장 없는 이력 유형
 * @param fromStatus 이 처리로 만든 장비면 null
 * @param ledgerEntryId 원장 처리에서 생긴 이력이면 그 원장 줄
 */
public record EquipmentEventResponse(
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
        OffsetDateTime createdAt) {}
