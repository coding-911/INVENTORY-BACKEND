package kr.co.unipoint.asset.equipment.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

/** 장비 이력 ({@code equipment.equipment_events}, 테이블 정의서 5.2). 넣기만 한다. */
@Entity
@Immutable
@Table(schema = "equipment", name = "equipment_events")
public class EquipmentEvent {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID equipmentId;

    private String eventType;

    private LocalDate businessDate;

    @Enumerated(EnumType.STRING)
    private EquipmentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    private EquipmentStatus toStatus;

    private UUID fromLocationId;

    private UUID toLocationId;

    private String oldValue;

    private String newValue;

    private UUID ledgerEntryId;

    private String sourceType;

    private UUID sourceId;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    protected EquipmentEvent() {}

    /**
     * 원장 줄 하나에 따른 이력. 새로 만든 장비면 이전 상태·위치가 null이다.
     *
     * @param eventType 처리 유형(예: {@code OPENING}, {@code TRANSFER})
     */
    public static EquipmentEvent ledger(
            UUID equipmentId,
            String eventType,
            LocalDate businessDate,
            EquipmentStatus fromStatus,
            EquipmentStatus toStatus,
            UUID fromLocationId,
            UUID toLocationId,
            UUID ledgerEntryId,
            String note,
            UUID actorId) {
        EquipmentEvent event = new EquipmentEvent();
        event.equipmentId = equipmentId;
        event.eventType = eventType;
        event.businessDate = businessDate;
        event.fromStatus = fromStatus;
        event.toStatus = toStatus;
        event.fromLocationId = fromLocationId;
        event.toLocationId = toLocationId;
        event.ledgerEntryId = ledgerEntryId;
        event.note = note;
        event.createdAt = Instant.now();
        event.createdBy = actorId;
        return event;
    }
}
