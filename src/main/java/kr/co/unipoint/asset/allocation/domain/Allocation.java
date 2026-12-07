package kr.co.unipoint.asset.allocation.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import org.hibernate.annotations.UuidGenerator;

/**
 * 배정 쓰기용 ({@code allocation.allocations}, 테이블 정의서 5.7). 화면 조회는 application의 {@code AllocationQueries}. 남은 수량 = 배정 수량 − 소진
 * 수량이고 활성일 때만 센다. 해제·소진돼도 행은 남긴다. 수량을 바꾸는 메서드는 이력({@link AllocationEvent})을 돌려주고 서비스가 저장한다.
 */
@Entity
@Table(schema = "allocation", name = "allocations")
public class Allocation {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID productId;

    private int quantity;

    private int consumedQuantity;

    @Enumerated(EnumType.STRING)
    private AllocationTarget targetType;

    private UUID projectId;

    private UUID loanDocumentId;

    @Enumerated(EnumType.STRING)
    private AllocationSource sourceType;

    private UUID sourceTradeLineId;

    @Enumerated(EnumType.STRING)
    private OwnerType ownerType;

    private UUID ownerPartnerId;

    private UUID equipmentId;

    @Enumerated(EnumType.STRING)
    private AllocationStatus status;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    protected Allocation() {}

    /**
     * 보유 재고에서 프로젝트에 배정한다. 배정 가능 수량 검사는 서비스가 한다.
     *
     * @param equipmentId 장비 배정이면 그 장비(수량 1), 아니면 null
     */
    public static Allocation ofStock(
            UUID projectId, OwnedProduct owned, UUID equipmentId, int quantity, String note, UUID actorId) {
        Allocation a = new Allocation();
        a.productId = owned.productId();
        a.ownerType = owned.ownerType();
        a.ownerPartnerId = owned.ownerPartnerId();
        a.equipmentId = equipmentId;
        a.quantity = quantity;
        a.targetType = AllocationTarget.PROJECT;
        a.projectId = projectId;
        a.sourceType = AllocationSource.STOCK;
        a.status = AllocationStatus.ACTIVE;
        a.note = blankToNull(note);
        a.createdAt = Instant.now();
        a.createdBy = actorId;
        return a;
    }

    /** 같은 출처·소유·장비로 다른 프로젝트에 {@code quantity}만큼 새로 배정한다(옮기기). */
    public Allocation copyTo(UUID projectId, int quantity, UUID actorId) {
        Allocation a = ofStock(
                projectId,
                new OwnedProduct(productId, ownerType, ownerPartnerId),
                equipmentId,
                quantity,
                note,
                actorId);
        a.sourceType = sourceType;
        a.sourceTradeLineId = sourceTradeLineId;
        return a;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 활성이 아니면 400 {@code ALLOCATION_STATE_INVALID}({@code details.status}). */
    public void checkActive() {
        if (status != AllocationStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ALLOCATION_STATE_INVALID, null, null, Map.of("status", status));
        }
    }

    /**
     * 수량·비고를 바꾼다. 장비 배정의 수량은 바꿀 수 없고, 소진 수량보다 적게 줄일 수 없다(INV-37). 소진 수량과 같아지면 소진으로 끝낸다. 늘릴 때 배정 가능 수량은
     * 서비스가 본다.
     *
     * @param newQuantity 그대로면 null
     * @param note null이면 그대로, 빈 문자열이면 비운다
     * @return 수량이 바뀌었으면 변경 이력, 아니면 null
     */
    public AllocationEvent change(Integer newQuantity, String note, String reason, UUID actorId) {
        checkActive();
        AllocationEvent event = null;
        if (newQuantity != null && newQuantity != quantity) {
            if (equipmentId != null) {
                throw BusinessException.invalidField("quantity", "EQUIPMENT_UNIT", "장비 배정은 수량을 바꿀 수 없습니다");
            }
            if (newQuantity < consumedQuantity) {
                throw BusinessException.invalidField("quantity", "BELOW_CONSUMED", "소진된 수량보다 적게 줄일 수 없습니다");
            }
            event = AllocationEvent.of(id, AllocationAction.CHANGE, newQuantity - quantity, reason, actorId);
            quantity = newQuantity;
            if (quantity == consumedQuantity) {
                status = AllocationStatus.CONSUMED;
            }
        }
        if (note != null) {
            this.note = blankToNull(note);
        }
        touch(actorId);
        return event;
    }

    /** 남은 수량을 모두 푼다. 소진된 수량은 그대로 남는다. */
    public AllocationEvent release(String reason, UUID actorId) {
        checkActive();
        int released = remainingQuantity();
        status = AllocationStatus.RELEASED;
        touch(actorId);
        return AllocationEvent.of(id, AllocationAction.RELEASE, released, reason, actorId);
    }

    /**
     * 다른 대상으로 옮길 {@code moving}만큼 푼다. 남은 수량 전부면 해제, 아니면 배정 수량을 줄인다. 남은 수량보다 많으면 400.
     */
    public AllocationEvent releaseForMove(int moving, String reason, UUID actorId) {
        checkActive();
        if (moving > remainingQuantity()) {
            throw BusinessException.invalidField("quantity", "EXCEEDS_REMAINING", "남은 배정 수량보다 많이 옮길 수 없습니다");
        }
        if (moving == remainingQuantity()) {
            return release(reason, actorId);
        }
        quantity -= moving;
        touch(actorId);
        return AllocationEvent.of(id, AllocationAction.RELEASE, moving, reason, actorId);
    }

    /** 출고로 {@code used}만큼 쓴다. 남은 수량이 0이 되면 소진. */
    public AllocationEvent consume(int used, UUID actorId) {
        consumedQuantity += used;
        if (consumedQuantity == quantity) {
            status = AllocationStatus.CONSUMED;
        }
        touch(actorId);
        return AllocationEvent.of(id, AllocationAction.CONSUME, used, null, actorId);
    }

    /** 활성일 때 배정 수량 − 소진 수량, 아니면 0. */
    public int remainingQuantity() {
        return status == AllocationStatus.ACTIVE ? quantity - consumedQuantity : 0;
    }

    public OwnedProduct owned() {
        return new OwnedProduct(productId, ownerType, ownerPartnerId);
    }

    public UUID id() {
        return id;
    }

    public UUID productId() {
        return productId;
    }

    public UUID projectId() {
        return projectId;
    }

    public UUID equipmentId() {
        return equipmentId;
    }

    public int quantity() {
        return quantity;
    }

    public AllocationSource sourceType() {
        return sourceType;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
