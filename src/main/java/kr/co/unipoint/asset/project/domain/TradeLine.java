package kr.co.unipoint.asset.project.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 거래 품목 ({@code project.trade_lines}, 테이블 정의서 5.5). 문서({@link TradeDocument})를 거쳐서만 만들고 바꾼다. 처리된 수량은 발주 입고가
 * 올린다(납품은 뒤 묶음). 잔량 = 수량 − 기준일 이전 처리 − 처리 − 마감 (재고 원장 처리 규칙 9.4). 뺀 줄은 지우지 않고 표시한다(변경 이력이
 * 가리키므로). 뺀 줄의 번호는 다시 쓰지 않는다.
 */
@Entity
@Table(schema = "project", name = "trade_lines")
@SQLRestriction("deleted_at IS NULL")
public class TradeLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private int lineNo;

    private UUID productId;

    private int quantity;

    private int openingFulfilledQuantity;

    private int fulfilledQuantity;

    private int closedQuantity;

    private String closedReason;

    private UUID closedBy;

    private Instant closedAt;

    @Enumerated(EnumType.STRING)
    private TradeRoute route;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected TradeLine() {}

    static TradeLine create(int lineNo, TradeLineFields fields, UUID actorId) {
        TradeLine line = new TradeLine();
        line.lineNo = lineNo;
        line.productId = fields.productId();
        line.quantity = fields.quantity();
        line.route = fields.route() == null ? TradeRoute.WAREHOUSE : fields.route();
        line.note = Project.blankToNull(fields.note());
        line.createdAt = Instant.now();
        line.createdBy = actorId;
        return line;
    }

    /** 제품·수량·경로·메모를 받은 값으로 맞춘다. 경로를 보내지 않으면 창고 경유. 바뀐 것이 없으면 그대로 둔다. */
    void change(TradeLineFields fields, UUID actorId) {
        if (sameAs(fields)) {
            return;
        }
        this.productId = fields.productId();
        this.quantity = fields.quantity();
        this.route = fields.route() == null ? TradeRoute.WAREHOUSE : fields.route();
        this.note = Project.blankToNull(fields.note());
        touch(actorId);
    }

    /** 제품·수량·경로·메모가 받은 값과 같은지. */
    public boolean sameAs(TradeLineFields fields) {
        TradeRoute newRoute = fields.route() == null ? TradeRoute.WAREHOUSE : fields.route();
        return productId.equals(fields.productId())
                && quantity == fields.quantity()
                && route == newRoute
                && Objects.equals(note, Project.blankToNull(fields.note()));
    }

    /** 기준일 이전 처리 수량(INV-55). 권한·월 마감·수량 한도는 서비스가 본다. */
    void changeOpeningFulfilled(int value, UUID actorId) {
        this.openingFulfilledQuantity = value;
        touch(actorId);
    }

    /**
     * 처리 수량을 더한다(입고·출고). 잔량을 넘지 않는지는 부르는 쪽이 본다(INV-26). 잔량이 마감된 품목은 정정으로만 오고(취소가 마감 수량에 더한 만큼까지), 더한
     * 만큼 마감 수량에서 빼 잔량 0을 유지한다.
     */
    void fulfill(int value, UUID actorId) {
        if (closed()) {
            if (value > closedQuantity) {
                throw new IllegalStateException("마감 수량보다 많이 처리할 수 없습니다: " + id);
            }
            this.closedQuantity -= value;
        }
        this.fulfilledQuantity += value;
        touch(actorId);
    }

    /**
     * 처리 수량을 되돌린다(입고·출고 취소). 잔량이 마감된 품목은 되돌린 만큼 마감 수량에 더한다: 마감은 "남은 것은 더 오지 않음"이라 잔량 0으로 종결을 유지한다.
     */
    void unfulfill(int value, UUID actorId) {
        this.fulfilledQuantity -= value;
        if (closed()) {
            this.closedQuantity += value;
        }
        touch(actorId);
    }

    /** 수량과 처리 수량을 같이 바꾼다(공급사 반품 환불·그 취소). 수량이 0 이하가 되지 않는지는 부르는 쪽이 본다. */
    void changeRefunded(int delta, UUID actorId) {
        this.quantity += delta;
        this.fulfilledQuantity += delta;
        touch(actorId);
    }

    /** 남은 잔량을 마감한다(재고 원장 처리 규칙 8.1). 남은 잔량이 0이어도 마감 표시는 남긴다. */
    void closeRemaining(String reason, UUID actorId) {
        this.closedQuantity += remainingQuantity();
        this.closedReason = reason;
        this.closedBy = actorId;
        this.closedAt = Instant.now();
        touch(actorId);
    }

    /** 문서에서 뺀다. 뺄 수 있는지(처리된 수량 0)는 서비스가 본다. */
    void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    public boolean deleted() {
        return deletedAt != null;
    }

    public TradeRoute route() {
        return route;
    }

    public String note() {
        return note;
    }

    /** 기준일 이전 처리 + 처리 + 마감. 이보다 수량을 줄일 수 없다(재고 원장 처리 규칙 11.2). */
    public int processedQuantity() {
        return openingFulfilledQuantity + fulfilledQuantity + closedQuantity;
    }

    /** 수량 − 처리된 수량. */
    public int remainingQuantity() {
        return quantity - processedQuantity();
    }

    /** 잔량 마감된 품목. 새 처리를 연결할 수 없다(INV-28). */
    public boolean closed() {
        return closedAt != null;
    }

    public UUID id() {
        return id;
    }

    public int lineNo() {
        return lineNo;
    }

    public UUID productId() {
        return productId;
    }

    public int quantity() {
        return quantity;
    }

    public int openingFulfilledQuantity() {
        return openingFulfilledQuantity;
    }

    public int fulfilledQuantity() {
        return fulfilledQuantity;
    }

    public int closedQuantity() {
        return closedQuantity;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }
}
