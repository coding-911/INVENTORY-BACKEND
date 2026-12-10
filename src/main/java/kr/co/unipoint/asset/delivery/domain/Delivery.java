package kr.co.unipoint.asset.delivery.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.UuidGenerator;

/**
 * 납품 회차 쓰기용 ({@code delivery.deliveries}, 테이블 정의서 5.8). 품목({@link DeliveryLine})을 함께 저장한다. 창고 출고는 ISSUE 처리 묶음을
 * 가리키고({@code transaction_id}), 직납은 처리 묶음 없이 매출·발주 품목만 가리킨다(WH-08).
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

    private String cancelReason;

    private UUID bundleId;

    private Integer bundleSetQuantity;

    private boolean componentShortage;

    @ElementCollection
    @CollectionTable(
            schema = "delivery",
            name = "delivery_bundle_components",
            joinColumns = @JoinColumn(name = "delivery_id"))
    private List<DeliveryBundleComponent> bundleComponents = new ArrayList<>();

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

    /** 현장 직납으로 확정된 회차(route DIRECT, status POSTED, 처리 묶음 없음). */
    public static Delivery direct(
            String deliveryNo,
            UUID projectId,
            UUID salesDocumentId,
            UUID customerPartnerId,
            LocalDate deliveryDate,
            String place,
            String note,
            UUID actorId) {
        Delivery delivery = warehouseIssue(
                deliveryNo, projectId, salesDocumentId, customerPartnerId, deliveryDate, place, null, note, actorId);
        delivery.route = DeliveryRoute.DIRECT;
        return delivery;
    }

    /**
     * 구성 묶음 납품이다(#90). 세트 수, 그때 구성, 구성품을 줄여 보냈는지를 남겨, 묶음 구성이 나중에 바뀌거나 사용 중지돼도 이 회차는 그대로다.
     *
     * @param components 구성품 id → 세트당 수량
     * @param componentShortage 구성품을 세트당 수량 × 세트 수보다 적게 보냈는지
     */
    public void bundle(UUID bundleId, int setQuantity, Map<UUID, Integer> components, boolean componentShortage) {
        this.bundleId = bundleId;
        this.bundleSetQuantity = setQuantity;
        components.forEach(
                (productId, quantity) -> bundleComponents.add(new DeliveryBundleComponent(productId, quantity)));
        this.componentShortage = componentShortage;
    }

    /** 품목을 더한다. 줄 번호는 1부터 차례로 붙는다. */
    public void addLine(UUID productId, int quantity, UUID salesLineId, UUID equipmentId) {
        addLine(productId, quantity, salesLineId, null, equipmentId);
    }

    /** @param purchaseLineId 직납이면 공급사 발주 품목 */
    public void addLine(UUID productId, int quantity, UUID salesLineId, UUID purchaseLineId, UUID equipmentId) {
        lines.add(DeliveryLine.of(lines.size() + 1, productId, quantity, salesLineId, purchaseLineId, equipmentId));
    }

    /** 직납 줄. 발주 품목과 대차 품목 중 하나만 준다. */
    public void addDirectLine(
            UUID productId, int quantity, UUID salesLineId, UUID purchaseLineId, UUID loanLineId, UUID equipmentId) {
        lines.add(DeliveryLine.of(
                lines.size() + 1, productId, quantity, salesLineId, purchaseLineId, loanLineId, equipmentId));
    }

    /** 출고 처리를 취소했다(재고 원장 처리 규칙 10절). 회차와 품목은 지우지 않고 남긴다. */
    public void cancel(UUID actorId) {
        this.status = DeliveryStatus.CANCELLED;
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 직납을 취소했다. 회차와 품목은 남기고 사유를 적는다. */
    public void cancelDirect(String reason, UUID actorId) {
        this.cancelReason = reason.strip();
        cancel(actorId);
    }

    /**
     * 고객 반품으로 품목의 반품 수량을 늘린다(재고 원장 처리 규칙 5.1). 납품 수량을 넘으면 400 {@code RETURN_EXCEEDS_DELIVERED}({@code details}에 남은
     * 수량).
     */
    public DeliveryLine returnLine(UUID lineId, int quantity, UUID actorId) {
        DeliveryLine line = line(lineId);
        int returnable = line.quantity() - line.returnedQuantity();
        if (quantity > returnable) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("deliveryLineId", lineId);
            details.put("returnable", returnable);
            details.put("requested", quantity);
            throw new BusinessException(ErrorCode.RETURN_EXCEEDS_DELIVERED, null, null, details);
        }
        line.addReturned(quantity);
        touch(actorId);
        return line;
    }

    /** 고객 반품 취소로 반품 수량을 되돌린다. */
    public DeliveryLine unreturnLine(UUID lineId, int quantity, UUID actorId) {
        DeliveryLine line = line(lineId);
        line.addReturned(-quantity);
        touch(actorId);
        return line;
    }

    /** 이 회차의 품목. 없으면 null. */
    public DeliveryLine findLine(UUID lineId) {
        return lines.stream().filter(l -> l.id().equals(lineId)).findFirst().orElse(null);
    }

    private DeliveryLine line(UUID lineId) {
        DeliveryLine line = findLine(lineId);
        if (line == null) {
            throw new IllegalStateException("이 회차의 품목이 아닙니다: " + lineId);
        }
        return line;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, null, null, null);
        }
    }

    public DeliveryRoute route() {
        return route;
    }

    public DeliveryStatus status() {
        return status;
    }

    public LocalDate deliveryDate() {
        return deliveryDate;
    }

    public UUID salesDocumentId() {
        return salesDocumentId;
    }

    public List<DeliveryLine> lines() {
        return List.copyOf(lines);
    }

    /** 이 회차를 만든 ISSUE 처리 묶음. */
    /** 구성 묶음 납품이면 그 묶음. 아니면 null. */
    public UUID bundleId() {
        return bundleId;
    }

    /** 납품 때의 구성품 id → 세트당 수량. 묶음 납품이 아니면 비어 있다. */
    public Map<UUID, Integer> bundleComponents() {
        Map<UUID, Integer> components = new LinkedHashMap<>();
        bundleComponents.forEach(c -> components.put(c.productId(), c.quantityPerSet()));
        return components;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public UUID projectId() {
        return projectId;
    }

    public UUID customerPartnerId() {
        return customerPartnerId;
    }

    public UUID id() {
        return id;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
