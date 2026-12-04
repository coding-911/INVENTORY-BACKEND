package kr.co.unipoint.asset.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

/**
 * 원장 줄 ({@code inventory.ledger_entries}, 테이블 정의서 4.1). 넣기만 하고 고치거나 지우지 않는다(INV-01, 트리거가 막는다). 처리 묶음이 만든다({@link
 * StockTransaction#line}). Item Code·제품명은 처리할 때의 값을 사본으로 남긴다.
 */
@Entity
@Immutable
@Table(schema = "inventory", name = "ledger_entries")
public class LedgerEntry {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID transactionId;

    private int lineNo;

    private UUID productId;

    private UUID locationId;

    @Enumerated(EnumType.STRING)
    private StockCondition stockCondition;

    @Enumerated(EnumType.STRING)
    private OwnerType ownerType;

    private UUID ownerPartnerId;

    private int quantityDelta;

    private LocalDate businessDate;

    private UUID equipmentId;

    private UUID pairId;

    private UUID reversalOfEntryId;

    private UUID tradeLineId;

    private String lotNo;

    private String itemCodeSnapshot;

    private String productNameSnapshot;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    protected LedgerEntry() {}

    static LedgerEntry of(
            UUID transactionId,
            int lineNo,
            StockKey key,
            int delta,
            LocalDate businessDate,
            ProductSnapshot product,
            UUID equipmentId,
            UUID pairId,
            String note,
            UUID actorId) {
        if (delta == 0) {
            throw new IllegalArgumentException("원장 수량은 0일 수 없습니다(INV-02)");
        }
        LedgerEntry entry = new LedgerEntry();
        entry.transactionId = transactionId;
        entry.lineNo = lineNo;
        entry.productId = key.productId();
        entry.locationId = key.locationId();
        entry.stockCondition = key.condition();
        entry.ownerType = key.ownerType();
        entry.ownerPartnerId = key.ownerPartnerId();
        entry.quantityDelta = delta;
        entry.businessDate = businessDate;
        entry.equipmentId = equipmentId;
        entry.pairId = pairId;
        entry.itemCodeSnapshot = product.itemCode();
        entry.productNameSnapshot = product.productName();
        entry.note = note == null || note.isBlank() ? null : note;
        entry.createdAt = Instant.now();
        entry.createdBy = actorId;
        return entry;
    }

    /** 발주 입고처럼 거래 품목에 연결한 줄이면 그 품목을 적는다. 저장 전에 부른다. */
    public LedgerEntry forTradeLine(UUID tradeLineId) {
        this.tradeLineId = tradeLineId;
        return this;
    }

    public UUID id() {
        return id;
    }

    public UUID equipmentId() {
        return equipmentId;
    }

    public UUID locationId() {
        return locationId;
    }

    public StockCondition stockCondition() {
        return stockCondition;
    }

    public int quantityDelta() {
        return quantityDelta;
    }

    public String note() {
        return note;
    }
}
