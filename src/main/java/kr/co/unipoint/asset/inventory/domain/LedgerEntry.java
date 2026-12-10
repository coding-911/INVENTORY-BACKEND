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

    private UUID loanLineId;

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

    /**
     * 이 줄을 취소하는 줄: 재고 키·업무 날짜·장비·거래 품목·대차 품목·제품 사본이 같고 수량은 반대다(INV-11). 한 줄은 한 번만 취소된다({@code
     * uq_ledger_entries_reversal_of_entry_id}, INV-10).
     */
    LedgerEntry reversedBy(UUID reversalTransactionId, int reversalLineNo, UUID reversalPairId, UUID actorId) {
        LedgerEntry entry = new LedgerEntry();
        entry.transactionId = reversalTransactionId;
        entry.lineNo = reversalLineNo;
        entry.productId = productId;
        entry.locationId = locationId;
        entry.stockCondition = stockCondition;
        entry.ownerType = ownerType;
        entry.ownerPartnerId = ownerPartnerId;
        entry.quantityDelta = -quantityDelta;
        entry.businessDate = businessDate;
        entry.equipmentId = equipmentId;
        entry.pairId = reversalPairId;
        entry.reversalOfEntryId = id;
        entry.tradeLineId = tradeLineId;
        entry.loanLineId = loanLineId;
        entry.lotNo = lotNo;
        entry.itemCodeSnapshot = itemCodeSnapshot;
        entry.productNameSnapshot = productNameSnapshot;
        entry.createdAt = Instant.now();
        entry.createdBy = actorId;
        return entry;
    }

    /** 재고 키. */
    public StockKey key() {
        return new StockKey(productId, locationId, stockCondition, ownerType, ownerPartnerId);
    }

    public UUID pairId() {
        return pairId;
    }

    public UUID tradeLineId() {
        return tradeLineId;
    }

    public UUID loanLineId() {
        return loanLineId;
    }

    public UUID reversalOfEntryId() {
        return reversalOfEntryId;
    }

    /** 발주 입고처럼 거래 품목에 연결한 줄이면 그 품목을 적는다. 저장 전에 부른다. */
    public LedgerEntry forTradeLine(UUID tradeLineId) {
        this.tradeLineId = tradeLineId;
        return this;
    }

    /** 차입 받기·대여 출고·대차에 연결한 초기 재고처럼 대차 품목에 연결한 줄이면 그 품목을 적는다(#89). 저장 전에 부른다. */
    public LedgerEntry forLoanLine(UUID loanLineId) {
        this.loanLineId = loanLineId;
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

    public UUID transactionId() {
        return transactionId;
    }

    public UUID createdBy() {
        return createdBy;
    }
}
