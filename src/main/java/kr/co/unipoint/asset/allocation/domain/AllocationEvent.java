package kr.co.unipoint.asset.allocation.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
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
}
