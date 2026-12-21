package kr.co.unipoint.asset.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import org.hibernate.annotations.UuidGenerator;

/**
 * 처리 묶음 ({@code inventory.stock_transactions}, 테이블 정의서 4.1). 원장 줄({@link LedgerEntry})의 머리다. 보통 바로 확정(POSTED)으로 만든다.
 * 승인이 필요한 처리(폐기)는 승인 대기(DRAFT)로 만들고 요청 줄({@link DraftLine})만 두었다가, 승인하면 확정하고 원장 줄을 쓰고 반려하면 반려(REJECTED)로,
 * 요청자가 거두면 거둠(WITHDRAWN)으로 남긴다.
 */
@Entity
@Table(schema = "inventory", name = "stock_transactions")
public class StockTransaction {

    private static final String POSTED = "POSTED";

    private static final String DRAFT = "DRAFT";

    private static final String REJECTED = "REJECTED";

    private static final String WITHDRAWN = "WITHDRAWN";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String transactionNo;

    @Enumerated(EnumType.STRING)
    private TransactionType transactionType;

    private LocalDate businessDate;

    private String status;

    private String requestId;

    private UUID relatedTransactionId;

    private String sourceType;

    private UUID sourceId;

    private UUID counterpartyPartnerId;

    private String reasonCode;

    private String reason;

    private String referenceNo;

    private UUID approvedBy;

    private Instant approvedAt;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    private Instant postedAt;

    private UUID postedBy;

    protected StockTransaction() {}

    /**
     * 확정된 처리 묶음.
     *
     * @param requestId 중복 요청 키(INV-08). 같은 키로는 묶음이 하나만 생긴다({@code uq_stock_transactions_request_id})
     * @param note 빈 문자열은 값 없음
     */
    public static StockTransaction posted(
            TransactionType type,
            String transactionNo,
            LocalDate businessDate,
            String requestId,
            String note,
            UUID actorId) {
        StockTransaction transaction = new StockTransaction();
        Instant now = Instant.now();
        transaction.transactionType = type;
        transaction.transactionNo = transactionNo;
        transaction.businessDate = businessDate;
        transaction.status = POSTED;
        transaction.requestId = requestId;
        transaction.note = note == null || note.isBlank() ? null : note;
        transaction.createdAt = now;
        transaction.createdBy = actorId;
        transaction.postedAt = now;
        transaction.postedBy = actorId;
        return transaction;
    }

    /**
     * 승인 대기 묶음. 원장 줄 없이 요청 줄만 둔다. 승인하면 {@link #approve}로 확정한다.
     *
     * @param businessDate 요청한 날. 승인하면 승인한 날로 바뀐다
     */
    public static StockTransaction draft(
            TransactionType type,
            String transactionNo,
            LocalDate businessDate,
            String requestId,
            String note,
            UUID actorId) {
        StockTransaction transaction = posted(type, transactionNo, businessDate, requestId, note, actorId);
        transaction.status = DRAFT;
        transaction.postedAt = null;
        transaction.postedBy = null;
        return transaction;
    }

    /**
     * 승인 대기 묶음을 승인해 확정한다. 업무 날짜는 승인한 날이 된다(3단계 확정 결정 ⑧). 원장 줄은 이 뒤에 쓴다.
     *
     * @throws IllegalStateException 승인 대기가 아니면
     */
    public void approve(LocalDate approvedDate, UUID approverId) {
        requireDraft();
        Instant now = Instant.now();
        this.businessDate = approvedDate;
        this.status = POSTED;
        this.approvedBy = approverId;
        this.approvedAt = now;
        this.postedAt = now;
        this.postedBy = approverId;
    }

    /**
     * 승인 대기 묶음을 반려로 끝낸다. 원장 줄 없이 요청 줄과 함께 남는다.
     *
     * @throws IllegalStateException 승인 대기가 아니면
     */
    public void reject() {
        requireDraft();
        this.status = REJECTED;
    }

    /**
     * 승인 대기 묶음을 요청자가 거뒀다. 원장 줄 없이 요청 줄과 함께 남고, 묶었던 장비·재고는 다시 쓸 수 있다.
     *
     * @throws IllegalStateException 승인 대기가 아니면
     */
    public void withdraw() {
        requireDraft();
        this.status = WITHDRAWN;
    }

    private void requireDraft() {
        if (!DRAFT.equals(status)) {
            throw new IllegalStateException("승인 대기 묶음이 아닙니다: " + id);
        }
    }

    /** 확정된 묶음인지. 승인 대기·반려 묶음에는 원장 줄이 없다. */
    public boolean posted() {
        return POSTED.equals(status);
    }

    /**
     * 원래 묶음의 줄을 취소하는 묶음(유형 REVERSAL). 원래 묶음과 같은 업무 날짜·출처·상대 거래처로 만들고 원래 묶음을 가리킨다(INV-11, 재고 원장 처리 규칙
     * 10절).
     *
     * @param reason 취소 사유. 비어 있지 않음
     */
    public static StockTransaction reversalOf(
            StockTransaction original, String transactionNo, String requestId, String reason, UUID actorId) {
        StockTransaction reversal =
                posted(TransactionType.REVERSAL, transactionNo, original.businessDate, requestId, null, actorId);
        reversal.relatedTransactionId = original.id;
        reversal.reason = reason.strip();
        reversal.sourceType = original.sourceType;
        reversal.sourceId = original.sourceId;
        reversal.counterpartyPartnerId = original.counterpartyPartnerId;
        reversal.referenceNo = original.referenceNo;
        return reversal;
    }

    /**
     * 정정으로 다시 기록한 묶음: 원래 유형 그대로 만들고 원래 묶음과 정정 사유를 남긴다(재고 원장 처리 규칙 2절 "정정"). 저장한 뒤 부른다.
     *
     * @param reason 정정 사유. 비어 있지 않음
     */
    public void correctionOf(UUID originalId, String reason) {
        this.relatedTransactionId = originalId;
        this.reason = reason.strip();
    }

    /**
     * 원래 줄을 취소하는 이 묶음의 줄. 묶음을 먼저 저장해 id가 생긴 뒤 부른다.
     *
     * @param pairId 원래 줄이 짝이면 이 묶음 안의 새 짝 값, 아니면 null
     */
    public LedgerEntry reversalLine(int lineNo, LedgerEntry original, UUID pairId) {
        if (id == null) {
            throw new IllegalStateException("처리 묶음을 먼저 저장해야 합니다");
        }
        return original.reversedBy(id, lineNo, pairId, createdBy);
    }

    /**
     * 업무 기록에서 만든 처리의 출처를 적는다. 저장 전에 부른다. inventory는 출처 모듈을 모르고 유형·id로만 남긴다(docs/dev/directory-structure.md 5절 규칙 2).
     *
     * @param referenceNo 빈 문자열은 값 없음
     */
    public void from(String sourceType, UUID sourceId, UUID counterpartyPartnerId, String referenceNo) {
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.counterpartyPartnerId = counterpartyPartnerId;
        this.referenceNo = referenceNo == null || referenceNo.isBlank() ? null : referenceNo.strip();
    }

    /**
     * 사유가 필요한 처리(발주 외 입고 등)의 사유를 적는다. 저장 전에 부른다.
     *
     * @param reasonCode 사유 코드. 예: {@code OVER_RECEIPT}
     * @param reason 사유. 비어 있지 않음
     */
    public void because(String reasonCode, String reason) {
        this.reasonCode = reasonCode;
        this.reason = reason.strip();
    }

    /**
     * 이 묶음의 원장 줄. 묶음을 먼저 저장해 id가 생긴 뒤 부른다.
     *
     * @param delta 0이 아님(INV-02). 시리얼 장비는 장비마다 ±1
     * @param equipmentId 시리얼 장비면 그 장비, 아니면 null
     * @param pairId 이동의 나가는 줄·들어오는 줄을 묶는 값, 아니면 null
     */
    public LedgerEntry line(
            int lineNo,
            StockKey key,
            int delta,
            ProductSnapshot product,
            UUID equipmentId,
            UUID pairId,
            String lineNote) {
        if (id == null) {
            throw new IllegalStateException("처리 묶음을 먼저 저장해야 합니다");
        }
        return LedgerEntry.of(id, lineNo, key, delta, businessDate, product, equipmentId, pairId, lineNote, createdBy);
    }

    public UUID id() {
        return id;
    }

    public String transactionNo() {
        return transactionNo;
    }

    /** 사유. 없으면 null. */
    public String reason() {
        return reason;
    }

    /** {@code DRAFT}(승인 대기)·{@code POSTED}(확정)·{@code REJECTED}(반려)·{@code WITHDRAWN}(거둠). */
    public String status() {
        return status;
    }

    public TransactionType transactionType() {
        return transactionType;
    }

    public LocalDate businessDate() {
        return businessDate;
    }

    public String sourceType() {
        return sourceType;
    }

    public UUID counterpartyPartnerId() {
        return counterpartyPartnerId;
    }

    public String reasonCode() {
        return reasonCode;
    }

    public UUID sourceId() {
        return sourceId;
    }
}
