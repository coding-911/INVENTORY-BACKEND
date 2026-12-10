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
     * 보유 재고에서 프로젝트·차입 상환에 배정한다. 배정 가능 수량 검사는 서비스가 한다.
     *
     * @param equipmentId 장비 배정이면 그 장비(수량 1), 아니면 null
     */
    public static Allocation ofStock(
            AllocationTargetKey target, OwnedProduct owned, UUID equipmentId, int quantity, String note, UUID actorId) {
        Allocation a = new Allocation();
        a.target(target);
        a.productId = owned.productId();
        a.ownerType = owned.ownerType();
        a.ownerPartnerId = owned.ownerPartnerId();
        a.equipmentId = equipmentId;
        a.quantity = quantity;
        a.sourceType = AllocationSource.STOCK;
        a.status = AllocationStatus.ACTIVE;
        a.note = blankToNull(note);
        a.createdAt = Instant.now();
        a.createdBy = actorId;
        return a;
    }

    /**
     * 확정 발주 품목의 아직 들어오지 않은 수량에서 프로젝트·차입 상환에 배정한다(예정 배정, #88). 소유는 입고할 때 정해진다. 발주 잔량 검사는 서비스가 한다.
     */
    public static Allocation ofPlanned(
            AllocationTargetKey target, UUID productId, UUID tradeLineId, int quantity, String note, UUID actorId) {
        Allocation a = new Allocation();
        a.target(target);
        a.productId = productId;
        a.quantity = quantity;
        a.sourceType = AllocationSource.PLANNED;
        a.sourceTradeLineId = tradeLineId;
        a.status = AllocationStatus.ACTIVE;
        a.note = blankToNull(note);
        a.createdAt = Instant.now();
        a.createdBy = actorId;
        return a;
    }

    /**
     * 입고·검수로 {@code converting}만큼 출처를 바꾼다(#88): 이 배정은 그만큼 소진되고(남은 수량이 0이면 소진), 같은 대상·출처 품목의 자사 소유 {@code to} 배정을
     * 새로 만든다. 새 배정의 배정한 사람은 이 배정을 만든 사람이다(자동 해제 알림을 받는다). 이력은 서비스가 {@link AllocationEvent#converted}로 남긴다.
     */
    public Allocation convertOut(int converting, AllocationSource to, UUID actorId) {
        checkActive();
        if (converting <= 0 || converting > remainingQuantity()) {
            throw new IllegalStateException("전환 수량이 남은 수량을 넘습니다: " + id);
        }
        consumedQuantity += converting;
        if (consumedQuantity == quantity) {
            status = AllocationStatus.CONSUMED;
        }
        touch(actorId);
        Allocation a = new Allocation();
        a.productId = productId;
        a.quantity = converting;
        a.targetType = targetType;
        a.projectId = projectId;
        a.loanDocumentId = loanDocumentId;
        a.sourceType = to;
        a.sourceTradeLineId = sourceTradeLineId;
        a.ownerType = OwnerType.OWN;
        a.status = AllocationStatus.ACTIVE;
        a.note = note;
        a.createdAt = Instant.now();
        a.createdBy = createdBy;
        return a;
    }

    /**
     * 처리 취소로 전환을 되돌릴 때 전환으로 생긴 이 배정에서 {@code reverting}만큼 뺀다. 남은 수량 전부면 소진된 수량이 있으면 그만큼으로 줄여 소진, 없으면 해제
     * 상태가 된다.
     */
    public void revertIn(int reverting, UUID actorId) {
        int remaining = remainingQuantity();
        if (reverting <= 0 || reverting > remaining) {
            throw new IllegalStateException("되돌릴 수량이 남은 수량을 넘습니다: " + id);
        }
        if (reverting < remaining) {
            quantity -= reverting;
        } else if (consumedQuantity > 0) {
            quantity = consumedQuantity;
            status = AllocationStatus.CONSUMED;
        } else {
            status = AllocationStatus.RELEASED;
        }
        touch(actorId);
    }

    /** 전환·소진을 되돌려 받는다: 소진 수량에서 {@code restoring}을 빼고 활성으로 돌아간다. 해제된 배정은 부르는 쪽이 거른다. */
    public void restore(int restoring, UUID actorId) {
        if (status == AllocationStatus.RELEASED || restoring <= 0 || restoring > consumedQuantity) {
            throw new IllegalStateException("되돌릴 수 없는 배정입니다: " + id);
        }
        consumedQuantity -= restoring;
        status = AllocationStatus.ACTIVE;
        touch(actorId);
    }

    /** 남은 수량 중 {@code releasing}만 푼다(자동 해제). 남은 수량 전부면 해제 상태. */
    public AllocationEvent releasePart(int releasing, String reason, UUID actorId) {
        checkActive();
        if (releasing >= remainingQuantity()) {
            return release(reason, actorId);
        }
        quantity -= releasing;
        touch(actorId);
        return AllocationEvent.of(id, AllocationAction.RELEASE, releasing, reason, actorId);
    }

    /** 같은 출처·소유·장비로 다른 대상에 {@code quantity}만큼 새로 배정한다(옮기기). */
    public Allocation copyTo(AllocationTargetKey target, int quantity, UUID actorId) {
        Allocation a = ofStock(
                target, new OwnedProduct(productId, ownerType, ownerPartnerId), equipmentId, quantity, note, actorId);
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
     * 다른 대상으로 {@code moving}만큼 내보낸다. 남은 수량 전부면 해제 상태가 되고, 아니면 배정 수량을 줄인다. 남은 수량보다 많으면 400. 이력은 새 배정을
     * 만든 뒤 {@link AllocationEvent#moved}로 남긴다.
     */
    public void moveOut(int moving, UUID actorId) {
        checkActive();
        if (moving > remainingQuantity()) {
            throw BusinessException.invalidField("quantity", "EXCEEDS_REMAINING", "남은 배정 수량보다 많이 옮길 수 없습니다");
        }
        if (moving == remainingQuantity()) {
            status = AllocationStatus.RELEASED;
        } else {
            quantity -= moving;
        }
        touch(actorId);
    }

    /** 출고로 {@code used}만큼 쓴다. 남은 수량이 0이 되면 소진. 이력의 처리 묶음은 부르는 쪽이 붙인다. */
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

    /** 차입 상환 배정이면 그 차입 문서. */
    public UUID loanDocumentId() {
        return loanDocumentId;
    }

    public AllocationTargetKey target() {
        return new AllocationTargetKey(targetType, projectId, loanDocumentId);
    }

    private void target(AllocationTargetKey target) {
        this.targetType = target.type();
        this.projectId = target.projectId();
        this.loanDocumentId = target.loanDocumentId();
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

    public UUID sourceTradeLineId() {
        return sourceTradeLineId;
    }

    public AllocationStatus status() {
        return status;
    }

    public int consumedQuantity() {
        return consumedQuantity;
    }

    public UUID createdBy() {
        return createdBy;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
