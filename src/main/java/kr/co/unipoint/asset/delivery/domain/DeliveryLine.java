package kr.co.unipoint.asset.delivery.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 납품 품목 ({@code delivery.delivery_lines}, 테이블 정의서 5.8). 회차({@link Delivery})를 거쳐서만 만든다. 시리얼 장비는 장비마다 한 줄(수량 1)이다. */
@Entity
@Table(schema = "delivery", name = "delivery_lines")
public class DeliveryLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private int lineNo;

    private UUID productId;

    private int quantity;

    private UUID salesLineId;

    private UUID purchaseLineId;

    private UUID loanLineId;

    private UUID equipmentId;

    private int returnedQuantity;

    protected DeliveryLine() {}

    static DeliveryLine of(
            int lineNo, UUID productId, int quantity, UUID salesLineId, UUID purchaseLineId, UUID equipmentId) {
        return of(lineNo, productId, quantity, salesLineId, purchaseLineId, null, equipmentId);
    }

    static DeliveryLine of(
            int lineNo,
            UUID productId,
            int quantity,
            UUID salesLineId,
            UUID purchaseLineId,
            UUID loanLineId,
            UUID equipmentId) {
        DeliveryLine line = new DeliveryLine();
        line.loanLineId = loanLineId;
        line.lineNo = lineNo;
        line.productId = productId;
        line.quantity = quantity;
        line.salesLineId = salesLineId;
        line.purchaseLineId = purchaseLineId;
        line.equipmentId = equipmentId;
        return line;
    }

    /** 고객 반품(+)·그 취소(−)로 반품 수량을 바꾼다. 납품 수량을 넘는지는 회차가 본다. */
    void addReturned(int delta) {
        this.returnedQuantity += delta;
    }

    public UUID id() {
        return id;
    }

    public UUID productId() {
        return productId;
    }

    public int quantity() {
        return quantity;
    }

    public UUID salesLineId() {
        return salesLineId;
    }

    public UUID purchaseLineId() {
        return purchaseLineId;
    }

    /** 차입 직납이면 대차 품목. */
    public UUID loanLineId() {
        return loanLineId;
    }

    public UUID equipmentId() {
        return equipmentId;
    }

    public int returnedQuantity() {
        return returnedQuantity;
    }
}
