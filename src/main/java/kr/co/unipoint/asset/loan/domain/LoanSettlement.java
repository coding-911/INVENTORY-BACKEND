package kr.co.unipoint.asset.loan.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * 대차 정산 기록 한 줄 ({@code loan.loan_settlements}, 테이블 정의서 5.9, #83). 정산할 때마다 대차 품목별로 남긴다(장비가 있으면 한 대씩). 대차 품목의 정산
 * 수량은 확정(POSTED) 기록의 합이다(INV-76, 점검 C13). 취소하면 CANCELLED로 남는다.
 */
@Entity
@Table(schema = "loan", name = "loan_settlements")
public class LoanSettlement {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID loanLineId;

    private LocalDate settledDate;

    @Enumerated(EnumType.STRING)
    private SettlementMethod method;

    private int quantity;

    private UUID settledProductId;

    private UUID equipmentId;

    @Enumerated(EnumType.STRING)
    private SettlementStatus status;

    private UUID transactionId;

    private UUID tradeDocumentId;

    private String note;

    private String cancelReason;

    private UUID reviewRequestId;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    protected LoanSettlement() {}

    /**
     * 확정된 정산 기록.
     *
     * @param transactionId 재고가 움직였으면 그 처리 묶음, 아니면 null(이미 내보낸 것의 전환)
     * @param tradeDocumentId 전환이면 그 거래 문서
     */
    public static LoanSettlement posted(
            UUID loanLineId,
            LocalDate settledDate,
            SettlementMethod method,
            int quantity,
            UUID settledProductId,
            UUID equipmentId,
            UUID transactionId,
            UUID tradeDocumentId,
            String note,
            UUID actorId) {
        LoanSettlement s = new LoanSettlement();
        s.loanLineId = loanLineId;
        s.settledDate = settledDate;
        s.method = method;
        s.quantity = quantity;
        s.settledProductId = settledProductId;
        s.equipmentId = equipmentId;
        s.status = SettlementStatus.POSTED;
        s.transactionId = transactionId;
        s.tradeDocumentId = tradeDocumentId;
        s.note = LoanDocument.blankToNull(note);
        s.createdAt = Instant.now();
        s.createdBy = actorId;
        return s;
    }

    /**
     * 승인 대기 정산 기록(동급 모델, #40·#83). 정산 수량에 들어가지 않고 재고도 움직이지 않는다. 승인하면 {@link #approve}, 반려하면 {@link #reject}.
     *
     * @param settledProductId 실제로 주고받을 제품(동급 모델)
     */
    public static LoanSettlement pending(
            UUID loanLineId,
            LocalDate settledDate,
            int quantity,
            UUID settledProductId,
            UUID equipmentId,
            String note,
            UUID actorId) {
        return pendingOf(loanLineId, settledDate, quantity, settledProductId, equipmentId, note, actorId);
    }

    /** 이 기록을 만든 승인 요청을 잇는다. 대기함이 처리가 끝난 요청의 내용을 이 기록으로 보인다. */
    public void requestedIn(UUID reviewRequestId) {
        this.reviewRequestId = reviewRequestId;
    }

    private static LoanSettlement pendingOf(
            UUID loanLineId,
            LocalDate settledDate,
            int quantity,
            UUID settledProductId,
            UUID equipmentId,
            String note,
            UUID actorId) {
        LoanSettlement s = posted(
                loanLineId,
                settledDate,
                SettlementMethod.IN_KIND,
                quantity,
                settledProductId,
                equipmentId,
                null,
                null,
                note,
                actorId);
        s.status = SettlementStatus.PENDING_APPROVAL;
        return s;
    }

    /** 승인한 날짜로 확정하고 처리 묶음을 잇는다. 대차 품목의 정산 수량은 서비스가 올린다. */
    public void approve(LocalDate date, UUID transactionId, UUID actorId) {
        this.status = SettlementStatus.POSTED;
        this.settledDate = date;
        this.transactionId = transactionId;
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 반려(또는 요청 철회). 사유는 취소 사유 칸에 남긴다. */
    public void reject(String reason, UUID actorId) {
        this.status = SettlementStatus.REJECTED;
        this.cancelReason = LoanDocument.blankToNull(reason);
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 요청자가 승인 요청을 거둬 끝낸다. 재고는 그대로다. */
    public void withdraw(String reason, UUID actorId) {
        this.status = SettlementStatus.WITHDRAWN;
        this.cancelReason = LoanDocument.blankToNull(reason);
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 확정 기록을 취소한다. 대차 품목의 정산 수량은 서비스가 되돌린다. */
    public void cancel(String reason, UUID actorId) {
        this.status = SettlementStatus.CANCELLED;
        this.cancelReason = LoanDocument.blankToNull(reason);
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public UUID loanLineId() {
        return loanLineId;
    }

    public LocalDate settledDate() {
        return settledDate;
    }

    public SettlementMethod method() {
        return method;
    }

    public int quantity() {
        return quantity;
    }

    public UUID settledProductId() {
        return settledProductId;
    }

    public UUID equipmentId() {
        return equipmentId;
    }

    public SettlementStatus status() {
        return status;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public UUID tradeDocumentId() {
        return tradeDocumentId;
    }
}
