package kr.co.unipoint.asset.delivery.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * 납품 회차 쓰기용 ({@code delivery.deliveries}, 테이블 정의서 5.8). 품목({@link DeliveryLine})을 함께 저장한다. 창고 출고는 ISSUE 처리 묶음을
 * 가리킨다({@code transaction_id}).
 */
@Entity
@Table(schema = "delivery", name = "deliveries")
public class Delivery {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String deliveryNo;

    private UUID projectId;

    private UUID salesDocumentId;

    private UUID customerPartnerId;

    private LocalDate deliveryDate;

    private String place;

    @Enumerated(EnumType.STRING)
    private DeliveryRoute route;

    @Enumerated(EnumType.STRING)
    private DeliveryStatus status;

    private UUID transactionId;

    private String note;

    @OneToMany(cascade = CascadeType.ALL)
    @JoinColumn(name = "delivery_id", nullable = false, updatable = false)
    @OrderBy("lineNo")
    private List<DeliveryLine> lines = new ArrayList<>();

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    protected Delivery() {}

    /**
     * 창고 출고로 확정된 회차(route WAREHOUSE, status POSTED).
     *
     * @param transactionId 같은 트랜잭션에서 만든 ISSUE 처리 묶음
     */
    public static Delivery warehouseIssue(
            String deliveryNo,
            UUID projectId,
            UUID salesDocumentId,
            UUID customerPartnerId,
            LocalDate deliveryDate,
            String place,
            UUID transactionId,
            String note,
            UUID actorId) {
        Delivery delivery = new Delivery();
        delivery.deliveryNo = deliveryNo;
        delivery.projectId = projectId;
        delivery.salesDocumentId = salesDocumentId;
        delivery.customerPartnerId = customerPartnerId;
        delivery.deliveryDate = deliveryDate;
        delivery.place = blankToNull(place);
        delivery.route = DeliveryRoute.WAREHOUSE;
        delivery.status = DeliveryStatus.POSTED;
        delivery.transactionId = transactionId;
        delivery.note = blankToNull(note);
        delivery.createdAt = Instant.now();
        delivery.createdBy = actorId;
        return delivery;
    }

    /** 품목을 더한다. 줄 번호는 1부터 차례로 붙는다. */
    public void addLine(UUID productId, int quantity, UUID salesLineId, UUID equipmentId) {
        lines.add(DeliveryLine.of(lines.size() + 1, productId, quantity, salesLineId, equipmentId));
    }

    /** 출고 처리를 취소했다(재고 원장 처리 규칙 10절). 회차와 품목은 지우지 않고 남긴다. */
    public void cancel(UUID actorId) {
        this.status = DeliveryStatus.CANCELLED;
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 이 회차를 만든 ISSUE 처리 묶음. */
    public UUID transactionId() {
        return transactionId;
    }

    public UUID id() {
        return id;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
