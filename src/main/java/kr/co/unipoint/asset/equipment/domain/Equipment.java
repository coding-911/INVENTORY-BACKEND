package kr.co.unipoint.asset.equipment.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import org.hibernate.annotations.UuidGenerator;

/**
 * 개별 장비 쓰기용 ({@code equipment.equipment}, 테이블 정의서 5.1). 화면 조회는 application의 {@code EquipmentQueries}. 원장 처리로 위치·상태가
 * 바뀌고 그때마다 이력({@link EquipmentEvent})을 남긴다.
 */
@Entity
@Table(schema = "equipment", name = "equipment")
public class Equipment {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID productId;

    private String serialNo;

    @Enumerated(EnumType.STRING)
    private SerialStatus serialStatus;

    @Enumerated(EnumType.STRING)
    private EquipmentStatus status;

    private UUID currentLocationId;

    @Enumerated(EnumType.STRING)
    private OwnerType ownerType;

    private UUID ownerPartnerId;

    private UUID projectId;

    private UUID deliveredPartnerId;

    private UUID replacedByEquipmentId;

    @Enumerated(EnumType.STRING)
    private OriginType originType;

    private LocalDate lastEventDate;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    protected Equipment() {}

    /**
     * 원장 처리(초기 재고·입고)로 재고 자리에 들어온 장비. 시리얼이 없으면 미확인(UNKNOWN)이다.
     *
     * @param businessDate 처리 날짜. 마지막 처리일이 된다
     */
    public static Equipment inStock(
            UUID productId,
            String serialNo,
            UUID locationId,
            EquipmentStatus status,
            OwnerType ownerType,
            UUID ownerPartnerId,
            LocalDate businessDate,
            UUID actorId) {
        Equipment equipment = new Equipment();
        equipment.productId = productId;
        equipment.serialNo = serialNo;
        equipment.serialStatus = serialNo == null ? SerialStatus.UNKNOWN : SerialStatus.CONFIRMED;
        equipment.status = status;
        equipment.currentLocationId = locationId;
        equipment.ownerType = ownerType;
        equipment.ownerPartnerId = ownerPartnerId;
        equipment.originType = OriginType.LEDGER;
        equipment.lastEventDate = businessDate;
        equipment.createdAt = Instant.now();
        equipment.createdBy = actorId;
        return equipment;
    }

    /** 원장 줄에 따라 위치·상태를 옮기고 마지막 처리일을 바꾼다. 날짜 순서는 처리 전에 본다({@code SerialEquipments.lockAt}). */
    public void moveTo(UUID locationId, EquipmentStatus newStatus, LocalDate businessDate, UUID actorId) {
        this.currentLocationId = locationId;
        this.status = newStatus;
        this.lastEventDate = businessDate;
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public UUID productId() {
        return productId;
    }

    public String serialNo() {
        return serialNo;
    }

    public EquipmentStatus status() {
        return status;
    }

    public UUID currentLocationId() {
        return currentLocationId;
    }

    public OwnerType ownerType() {
        return ownerType;
    }

    public UUID ownerPartnerId() {
        return ownerPartnerId;
    }

    public LocalDate lastEventDate() {
        return lastEventDate;
    }
}
