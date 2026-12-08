package kr.co.unipoint.asset.allocation.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 배정 이력 한 줄 ({@code allocation.allocation_events}, 테이블 정의서 5.7). 고치거나 지우지 않는다. 수량의 뜻은 {@link AllocationAction}. */
@Entity
@Table(schema = "allocation", name = "allocation_events")
public class AllocationEvent {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID allocationId;

    @Enumerated(EnumType.STRING)
    private AllocationAction action;

    private int quantity;

    private String reason;

    private UUID actedBy;

    private Instant actedAt;

    private UUID relatedAllocationId;

    private UUID transactionId;

    protected AllocationEvent() {}

    public static AllocationEvent of(
            UUID allocationId, AllocationAction action, int quantity, String reason, UUID actorId) {
        AllocationEvent e = new AllocationEvent();
        e.allocationId = allocationId;
        e.action = action;
        e.quantity = quantity;
        e.reason = reason == null || reason.isBlank() ? null : reason;
        e.actedBy = actorId;
        e.actedAt = Instant.now();
        return e;
    }

    /** 이 이력을 만든 재고 처리 묶음(전환·소진·자동 해제와 그 되돌림). 저장하기 전에 부른다. */
    public AllocationEvent inTransaction(UUID stockTransactionId) {
        this.transactionId = stockTransactionId;
        return this;
    }

    /**
     * 전환 두 줄(#88): 전환 전 배정과 전환 뒤 배정에 같은 수량으로 남기고 서로 상대 배정을 가리킨다. 처리 취소로 되돌리면 음수.
     *
     * @param fromId 전환 전(예정·검수 대기) 배정
     * @param toId 전환 뒤(검수 대기·보유) 배정
     */
    public static List<AllocationEvent> converted(
            UUID fromId, UUID toId, int quantity, String reason, UUID transactionId, UUID actorId) {
        AllocationEvent out = of(fromId, AllocationAction.CONVERT, quantity, reason, actorId);
        out.relatedAllocationId = toId;
        out.transactionId = transactionId;
        AllocationEvent in = of(toId, AllocationAction.CONVERT, quantity, reason, actorId);
        in.relatedAllocationId = fromId;
        in.transactionId = transactionId;
        in.actedAt = out.actedAt;
        return List.of(out, in);
    }

    public UUID allocationId() {
        return allocationId;
    }

    public AllocationAction action() {
        return action;
    }

    public int quantity() {
        return quantity;
    }

    public UUID relatedAllocationId() {
        return relatedAllocationId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    /** 옮김 두 줄: 원래 배정의 {@code MOVE_OUT}과 새 배정의 {@code MOVE_IN}. 서로 상대 배정을 가리킨다. */
    public static List<AllocationEvent> moved(UUID fromId, UUID toId, int quantity, String reason, UUID actorId) {
        AllocationEvent out = of(fromId, AllocationAction.MOVE_OUT, quantity, reason, actorId);
        out.relatedAllocationId = toId;
        AllocationEvent in = of(toId, AllocationAction.MOVE_IN, quantity, reason, actorId);
        in.relatedAllocationId = fromId;
        in.actedAt = out.actedAt;
        return List.of(out, in);
    }
}
