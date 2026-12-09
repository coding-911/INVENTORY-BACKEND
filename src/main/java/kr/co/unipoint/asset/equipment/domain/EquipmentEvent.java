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

    /** 출처 유형: 거래 문서. */
    public static final String SOURCE_TRADE_DOCUMENT = "TRADE_DOCUMENT";

    /** 출처 유형: 납품 회차(직납). */
    public static final String SOURCE_DELIVERY = "DELIVERY";

    /** 직납 취소 이력 유형. */
    public static final String DIRECT_DELIVERY_CANCELLED = "DIRECT_DELIVERY_CANCELLED";

    /** 현장 수리 이력 유형. */
    public static final String FIELD_REPAIR = "FIELD_REPAIR";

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
     * 원장 없이 값만 바뀐 이력(시리얼 수정·확인, 메모 수정). 상태·위치는 그대로라 비운다.
     *
     * @param eventType {@code SERIAL_CORRECTED}·{@code SERIAL_CONFIRMED}·{@code NOTE_CHANGED}
     * @param note 시리얼 수정이면 사유
     */
    public static EquipmentEvent valueChanged(
            UUID equipmentId,
            String eventType,
            LocalDate businessDate,
            String oldValue,
            String newValue,
            String note,
            UUID actorId) {
        EquipmentEvent event = new EquipmentEvent();
        event.equipmentId = equipmentId;
        event.eventType = eventType;
        event.businessDate = businessDate;
        event.oldValue = oldValue;
        event.newValue = newValue;
        event.note = note;
        event.createdAt = Instant.now();
        event.createdBy = actorId;
        return event;
    }

    /**
     * 기준일 이전 납품 장비 등록 (이력 유형 {@code PRE_CUTOVER_DELIVERY}). 날짜는 납품일이다.
     *
     * @param salesDocumentId 연결한 매출 문서. 없으면 null
     */
    public static EquipmentEvent preCutoverDelivery(
            UUID equipmentId, LocalDate deliveredDate, UUID salesDocumentId, String note, UUID actorId) {
        EquipmentEvent event = new EquipmentEvent();
        event.equipmentId = equipmentId;
        event.eventType = OriginType.PRE_CUTOVER_DELIVERY.name();
        event.businessDate = deliveredDate;
        event.toStatus = EquipmentStatus.DELIVERED;
        if (salesDocumentId != null) {
            event.sourceType = SOURCE_TRADE_DOCUMENT;
            event.sourceId = salesDocumentId;
        }
        event.note = note;
        event.createdAt = Instant.now();
        event.createdBy = actorId;
        return event;
    }

    /**
     * 현장 직납(이력 유형 {@code DIRECT_DELIVERY}·납품 완료가 됨) 또는 그 취소({@code DIRECT_DELIVERY_CANCELLED}·입고 취소가 됨). 날짜는 납품일, 출처는
     * 납품 회차다.
     *
     * @param note 취소면 사유
     */
    public static EquipmentEvent directDelivery(
            UUID equipmentId, boolean cancelled, LocalDate deliveryDate, UUID deliveryId, String note, UUID actorId) {
        EquipmentEvent event = new EquipmentEvent();
        event.equipmentId = equipmentId;
        event.eventType = cancelled ? DIRECT_DELIVERY_CANCELLED : OriginType.DIRECT_DELIVERY.name();
        event.businessDate = deliveryDate;
        event.fromStatus = cancelled ? EquipmentStatus.DELIVERED : null;
        event.toStatus = cancelled ? EquipmentStatus.RECEIPT_CANCELLED : EquipmentStatus.DELIVERED;
        event.sourceType = SOURCE_DELIVERY;
        event.sourceId = deliveryId;
        event.note = note;
        event.createdAt = Instant.now();
        event.createdBy = actorId;
        return event;
    }

    /**
     * 현장 수리 (재고 원장 처리 규칙 5.7). 재고·상태·위치는 그대로라 비우고 날짜와 내용만 남긴다.
     *
     * @param businessDate 고친 날
     * @param note 고친 내용
     */
    public static EquipmentEvent fieldRepair(UUID equipmentId, LocalDate businessDate, String note, UUID actorId) {
        EquipmentEvent event = new EquipmentEvent();
        event.equipmentId = equipmentId;
        event.eventType = FIELD_REPAIR;
        event.businessDate = businessDate;
        event.note = note;
        event.createdAt = Instant.now();
        event.createdBy = actorId;
        return event;
    }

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

    public UUID id() {
        return id;
    }
}
