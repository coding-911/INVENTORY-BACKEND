package kr.co.unipoint.asset.delivery.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * 고객 반품 기록 ({@code delivery.delivery_returns}, 테이블 정의서 5.9). 납품 품목 하나에서 돌려받은 수량이다. 기준일 이전 납품 장비처럼 납품 기록이 없으면
 * 품목 없이 장비만 남는다. 처리 취소로 되돌리면 행을 지우지 않고 취소로 표시한다.
 */
@Entity
@Table(schema = "delivery", name = "delivery_returns")
public class DeliveryReturn {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID deliveryLineId;

    private UUID equipmentId;

    private int quantity;

    private LocalDate returnDate;

    private UUID transactionId;

    private String reason;

    private Instant cancelledAt;

    private UUID cancelledBy;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    protected DeliveryReturn() {}

    /**
     * @param deliveryLineId 납품 기록이 없으면 null
     * @param equipmentId 시리얼 장비면 그 장비, 아니면 null
     * @param transactionId 같은 트랜잭션에서 만든 CUSTOMER_RETURN 처리 묶음
     */
    public static DeliveryReturn of(
            UUID deliveryLineId,
            UUID equipmentId,
            int quantity,
            LocalDate returnDate,
            UUID transactionId,
            String reason,
            UUID actorId) {
        DeliveryReturn r = new DeliveryReturn();
        r.deliveryLineId = deliveryLineId;
        r.equipmentId = equipmentId;
        r.quantity = quantity;
        r.returnDate = returnDate;
        r.transactionId = transactionId;
        r.reason = reason.strip();
        r.createdAt = Instant.now();
        r.createdBy = actorId;
        return r;
    }

    /** 처리 취소로 되돌렸다. */
    public void cancel(UUID actorId) {
        this.cancelledAt = Instant.now();
        this.cancelledBy = actorId;
        this.updatedAt = cancelledAt;
        this.updatedBy = actorId;
    }

    public UUID deliveryLineId() {
        return deliveryLineId;
    }

    public int quantity() {
        return quantity;
    }
}
