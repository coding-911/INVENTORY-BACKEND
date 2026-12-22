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
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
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

    private String note;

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

    /**
     * 기준일 이전에 고객에게 납품한 장비 (확정 사항 #50, 재고 원장 처리 규칙 9.4). 원장 없이 납품 완료 상태로 만든다. 재고 자리가 없고 납품처·프로젝트를
     * 가리킨다.
     *
     * @param serialNo null이면 미확인
     * @param deliveredDate 납품일. 마지막 처리일이 된다
     */
    public static Equipment preCutoverDelivery(
            UUID productId,
            String serialNo,
            UUID deliveredPartnerId,
            UUID projectId,
            LocalDate deliveredDate,
            String note,
            UUID actorId) {
        Equipment equipment = new Equipment();
        equipment.productId = productId;
        equipment.serialNo = serialNo;
        equipment.serialStatus = serialNo == null ? SerialStatus.UNKNOWN : SerialStatus.CONFIRMED;
        equipment.status = EquipmentStatus.DELIVERED;
        equipment.ownerType = OwnerType.OWN;
        equipment.deliveredPartnerId = deliveredPartnerId;
        equipment.projectId = projectId;
        equipment.originType = OriginType.PRE_CUTOVER_DELIVERY;
        equipment.lastEventDate = deliveredDate;
        equipment.note = blankToNull(note);
        equipment.createdAt = Instant.now();
        equipment.createdBy = actorId;
        return equipment;
    }

    /**
     * 현장 직납으로 고객사에 바로 간 장비(창고 재고 없음, WH-08). 차입 직납이면 빌려준 업체 소유다.
     *
     * @param lenderId 차입 직납이면 빌려준 업체, 아니면 null(자사 소유)
     */
    public static Equipment directDelivery(
            UUID productId,
            String serialNo,
            UUID lenderId,
            UUID deliveredPartnerId,
            UUID projectId,
            LocalDate deliveredDate,
            UUID actorId) {
        Equipment equipment =
                preCutoverDelivery(productId, serialNo, deliveredPartnerId, projectId, deliveredDate, null, actorId);
        equipment.originType = OriginType.DIRECT_DELIVERY;
        if (lenderId != null) {
            equipment.ownerType = OwnerType.THIRD_PARTY;
            equipment.ownerPartnerId = lenderId;
        }
        return equipment;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 시리얼을 바꾸거나 미확인 시리얼을 채운다. 확인된 시리얼이 된다. 겹침·권한은 서비스가 본다(INV-17·61). */
    public void changeSerial(String value, UUID actorId) {
        this.serialNo = value;
        this.serialStatus = SerialStatus.CONFIRMED;
        touch(actorId);
    }

    /** 메모를 바꾼다. 빈 문자열은 값 없음. */
    public void changeNote(String value, UUID actorId) {
        this.note = blankToNull(value);
        touch(actorId);
    }

    /**
     * 원장 줄에 따라 위치·상태를 옮기고 마지막 처리일을 바꾼다. 날짜 순서는 처리 전에 본다({@code SerialEquipments.lockAt}). 납품 완료 장비가 돌아오거나(고객 반품·교체
     * 회수) 임시 설치 장비가 현장을 떠나면 납품처·프로젝트를 비운다. 처리 취소로 다시 납품 완료가 되면 그 처리의 프로젝트·납품처를 다시 적는다.
     */
    public void moveTo(UUID locationId, EquipmentStatus newStatus, LocalDate businessDate, UUID actorId) {
        if (this.status == EquipmentStatus.DELIVERED || this.status == EquipmentStatus.TEMP_INSTALLED) {
            this.projectId = null;
            this.deliveredPartnerId = null;
        }
        this.currentLocationId = locationId;
        this.status = newStatus;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /** 고객사 현장에 임시 설치한 장비의 프로젝트를 적는다(INV-40). 위치·상태는 원장 줄로 이미 옮겼다({@link #moveTo}). 현장을 떠나면 비운다. */
    public void installFor(UUID projectId, UUID actorId) {
        this.projectId = projectId;
        touch(actorId);
    }

    /** 출고로 고객에게 나갔다. 재고 자리를 비우고 납품처·프로젝트를 적는다(재고 원장 처리 규칙 6절 정방향). */
    public void deliver(UUID projectId, UUID deliveredPartnerId, LocalDate businessDate, UUID actorId) {
        this.currentLocationId = null;
        this.status = EquipmentStatus.DELIVERED;
        this.projectId = projectId;
        this.deliveredPartnerId = deliveredPartnerId;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /**
     * 처리 취소로 원래 처리 전 자리로 되돌린다. 납품 완료였으면(출고 취소) 납품처·프로젝트를 비운다. 마지막 처리일도 취소하지 않은 처리 중 마지막 날짜로 되돌린다(재고 원장 처리
     * 규칙 10절).
     */
    public void moveBack(UUID locationId, EquipmentStatus newStatus, LocalDate lastDate, UUID actorId) {
        // 다른 시리얼로 바뀐 장비와 공급사 교환으로 반품한 장비(EQ11)는 처리 취소로 연결이 끊긴다.
        if (this.status == EquipmentStatus.REPLACED || this.status == EquipmentStatus.RETURNED_TO_SUPPLIER) {
            this.replacedByEquipmentId = null;
        }
        moveTo(locationId, newStatus, lastDate, actorId);
    }

    /** 다른 장비로 바뀌었다(수리 받기의 다른 시리얼). 재고 자리를 비우고 교체됨으로 끝내고 새 장비를 가리킨다. 처리 취소로 되돌린다. */
    public void replaceWith(UUID newEquipmentId, LocalDate businessDate, UUID actorId) {
        this.currentLocationId = null;
        this.status = EquipmentStatus.REPLACED;
        this.replacedByEquipmentId = newEquipmentId;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /** 교체해 주기로 회수한 장비가 대체 장비와 이어진다. 상태는 반품과 같이 검수 대기다(재고 원장 처리 규칙 5.5). 처리 취소로 끊는다. */
    public void linkReplacement(UUID replacementId, UUID actorId) {
        this.replacedByEquipmentId = replacementId;
        touch(actorId);
    }

    /** 교체해 주기 취소. */
    public void unlinkReplacement(UUID actorId) {
        this.replacedByEquipmentId = null;
        touch(actorId);
    }

    /** 공급사에 반품했다. 재고 자리를 비우고 공급사 반품으로 끝낸다. 처리 취소로 되돌린다. */
    public void returnToSupplier(LocalDate businessDate, UUID actorId) {
        this.currentLocationId = null;
        this.status = EquipmentStatus.RETURNED_TO_SUPPLIER;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /** 대차 정산으로 다른 업체에 넘어갔다(상환·반환·현물 회수·매출 전환). 재고 자리를 비우고 타사로 이전으로 끝낸다. 처리 취소로 되돌린다. */
    public void transferOut(LocalDate businessDate, UUID actorId) {
        if (this.status == EquipmentStatus.TEMP_INSTALLED) {
            this.projectId = null;
        }
        this.currentLocationId = null;
        this.status = EquipmentStatus.TRANSFERRED_OUT;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /** 소유를 바꾼다(대차 매입 전환과 그 취소). 장비 소유는 장비가 있는 재고 자리의 소유를 따른다. */
    public void changeOwner(OwnerType newOwnerType, UUID newOwnerPartnerId, UUID actorId) {
        this.ownerType = newOwnerType;
        this.ownerPartnerId = newOwnerType == OwnerType.OWN ? null : newOwnerPartnerId;
        touch(actorId);
    }

    /** 폐기했다. 재고 자리를 비우고 폐기로 끝낸다. 이력은 남는다(재고 원장 처리 규칙 5.6). 처리 취소로 되돌린다. */
    public void dispose(LocalDate businessDate, UUID actorId) {
        this.currentLocationId = null;
        this.status = EquipmentStatus.DISPOSED;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /** 실사에서 장부에만 있었다. 재고 자리를 비우고 분실로 바꾼다(재고 원장 처리 규칙 12.2). 찾으면 실사 조정으로 되돌린다. */
    public void lose(LocalDate businessDate, UUID actorId) {
        this.currentLocationId = null;
        this.status = EquipmentStatus.LOST;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    /** 직납을 취소했다. 받은 적이 없는 기록이라 입고 취소와 같이 끝낸다(시리얼 겹침에서 빠짐). */
    public void cancelDirectDelivery(LocalDate businessDate, UUID actorId) {
        this.projectId = null;
        this.deliveredPartnerId = null;
        cancelReceipt(businessDate, actorId);
    }

    /** 들여온 처리(초기 재고·입고)를 취소했다. 재고 자리를 비우고 입고 취소로 끝낸다. 지우지 않는다(재고 원장 처리 규칙 10절). */
    public void cancelReceipt(LocalDate businessDate, UUID actorId) {
        if (this.status == EquipmentStatus.TEMP_INSTALLED) {
            this.projectId = null;
        }
        this.currentLocationId = null;
        this.status = EquipmentStatus.RECEIPT_CANCELLED;
        this.lastEventDate = businessDate;
        touch(actorId);
    }

    public UUID id() {
        return id;
    }

    public SerialStatus serialStatus() {
        return serialStatus;
    }

    public String note() {
        return note;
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

    public UUID projectId() {
        return projectId;
    }

    /** 이 장비를 대신한 장비(교체). 없으면 null. */
    public UUID replacedByEquipmentId() {
        return replacedByEquipmentId;
    }

    public UUID deliveredPartnerId() {
        return deliveredPartnerId;
    }

    public OriginType originType() {
        return originType;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
