package kr.co.unipoint.asset.project.domain;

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
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 거래 문서(발주서·매출·선발주) 쓰기용 ({@code project.trade_documents}, 테이블 정의서 5.4). 품목({@link TradeLine})을 함께 저장한다. 화면 조회는
 * application의 {@code TradeDocumentQueries}. 상태별로 무엇을 고칠 수 있는지는 서비스가 본다(재고 원장 처리 규칙 11절).
 */
@Entity
@Table(schema = "project", name = "trade_documents")
@SQLRestriction("deleted_at IS NULL")
public class TradeDocument {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID projectId;

    @Enumerated(EnumType.STRING)
    private TradeType tradeType;

    private UUID partnerId;

    private String documentNo;

    private LocalDate documentDate;

    @Enumerated(EnumType.STRING)
    private TradeDocumentStatus status;

    private UUID copiedFromDocumentId;

    private String note;

    @OneToMany(cascade = CascadeType.ALL)
    @JoinColumn(name = "document_id", nullable = false, updatable = false)
    @OrderBy("lineNo")
    private List<TradeLine> lines = new ArrayList<>();

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected TradeDocument() {}

    /** 작성 중으로 만든다. 재고는 바뀌지 않는다(PO-04). */
    public static TradeDocument create(TradeType tradeType, TradeDocumentFields fields, UUID actorId) {
        TradeDocument document = new TradeDocument();
        document.projectId = fields.projectId();
        document.tradeType = tradeType;
        document.partnerId = fields.partnerId();
        document.documentNo = Project.blankToNull(fields.documentNo());
        document.documentDate = fields.documentDate();
        document.note = Project.blankToNull(fields.note());
        document.status = TradeDocumentStatus.DRAFT;
        document.createdAt = Instant.now();
        document.createdBy = actorId;
        return document;
    }

    /** 매입·선발주 문서를 복사한 작성 중 매출 문서. 출처만 남기고 이후 두 문서는 독립이다(PRJ-04). 품목은 서비스가 더한다. */
    public static TradeDocument copyToSales(TradeDocumentFields fields, UUID sourceDocumentId, UUID actorId) {
        TradeDocument document = create(TradeType.SALES, fields, actorId);
        document.copiedFromDocumentId = sourceDocumentId;
        return document;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 보낸 머리 항목(null 아님)만 바꾼다. 상태별로 바꿀 수 있는지는 서비스가 본다. */
    public void change(TradeDocumentFields fields, UUID actorId) {
        if (fields.projectId() != null) {
            this.projectId = fields.projectId();
        }
        if (fields.partnerId() != null) {
            this.partnerId = fields.partnerId();
        }
        if (fields.documentNo() != null) {
            this.documentNo = Project.blankToNull(fields.documentNo());
        }
        if (fields.documentDate() != null) {
            this.documentDate = fields.documentDate();
        }
        if (fields.note() != null) {
            this.note = Project.blankToNull(fields.note());
        }
        touch(actorId);
    }

    /** 품목을 더한다. 줄 번호는 뺀 줄까지 포함한 최대 + 1을 서비스가 준다({@code TradeDocumentRepository.maxLineNo}). */
    public TradeLine addLine(int lineNo, TradeLineFields fields, UUID actorId) {
        TradeLine line = TradeLine.create(lineNo, fields, actorId);
        lines.add(line);
        touch(actorId);
        return line;
    }

    public void changeLine(TradeLine line, TradeLineFields fields, UUID actorId) {
        line.change(fields, actorId);
        touch(actorId);
    }

    public void changeOpeningFulfilled(TradeLine line, int value, UUID actorId) {
        line.changeOpeningFulfilled(value, actorId);
        touch(actorId);
    }

    /** 줄을 지우지 않고 뺀 것으로 표시한다(변경 이력이 줄을 가리킨다). */
    public void removeLine(TradeLine line, UUID actorId) {
        line.delete(actorId);
        touch(actorId);
    }

    /** 작성 중 → 확정. 상태·품목 검사는 서비스가 한다. */
    public void confirm(UUID actorId) {
        this.status = TradeDocumentStatus.CONFIRMED;
        touch(actorId);
    }

    /** 확정 → 취소. 처리·배정이 없는지는 서비스가 본다. 취소 문서는 아무것도 고칠 수 없다. */
    public void cancel(UUID actorId) {
        this.status = TradeDocumentStatus.CANCELLED;
        touch(actorId);
    }

    /** 품목의 남은 잔량을 마감한다(재고 원장 처리 규칙 8.1). 모든 품목이 끝나면 완료는 서비스가 {@link #completeIfDone}으로. */
    public void closeLine(TradeLine line, String reason, UUID actorId) {
        line.closeRemaining(reason, actorId);
        touch(actorId);
    }

    /** 입고·출고 수량을 품목에 더하고, 마감 사유가 있으면 남은 잔량을 마감한다. */
    public void fulfill(TradeLine line, int quantity, String closeReason, UUID actorId) {
        line.fulfill(quantity, actorId);
        if (closeReason != null) {
            line.closeRemaining(closeReason, actorId);
        }
        touch(actorId);
    }

    /** 입고·출고 취소로 품목의 처리 수량을 되돌린다. */
    public void revert(TradeLine line, int quantity, UUID actorId) {
        line.unfulfill(quantity, actorId);
        touch(actorId);
    }

    /** 공급사 반품 환불(−)과 그 취소(+): 품목 수량과 처리 수량을 같이 바꾼다(잔량 그대로, 재고 원장 처리 규칙 5.3). */
    public void changeRefunded(TradeLine line, int delta, UUID actorId) {
        line.changeRefunded(delta, actorId);
        touch(actorId);
    }

    /** 완료된 문서에 잔량이 생기면 확정으로 돌린다(재고 원장 처리 규칙 10절, #62). */
    public void reopenIfRemaining(UUID actorId) {
        if (status == TradeDocumentStatus.COMPLETED
                && lines().stream().anyMatch(line -> line.remainingQuantity() > 0)) {
            this.status = TradeDocumentStatus.CONFIRMED;
            touch(actorId);
        }
    }

    /** 확정 문서의 모든 품목 잔량이 0이면 완료로 바꾼다(재고 원장 처리 규칙 11.1). */
    public void completeIfDone(UUID actorId) {
        if (status == TradeDocumentStatus.CONFIRMED
                && lines().stream().allMatch(line -> line.remainingQuantity() == 0)) {
            this.status = TradeDocumentStatus.COMPLETED;
            touch(actorId);
        }
    }

    /** 소프트 삭제. 복구는 저장소의 {@code restore}(삭제된 행은 엔티티로 읽지 않는다, PRJ-05). 지울 수 있는지는 서비스가 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    /** 처리된 수량(기준일 이전 처리 포함)이 있는 품목이 있는지. */
    public boolean hasProcessing() {
        return lines().stream().anyMatch(line -> line.processedQuantity() > 0);
    }

    public UUID id() {
        return id;
    }

    public TradeType tradeType() {
        return tradeType;
    }

    public UUID projectId() {
        return projectId;
    }

    public UUID partnerId() {
        return partnerId;
    }

    public String documentNo() {
        return documentNo;
    }

    public LocalDate documentDate() {
        return documentDate;
    }

    public String note() {
        return note;
    }

    public TradeDocumentStatus status() {
        return status;
    }

    /** 빼지 않은 줄. */
    public List<TradeLine> lines() {
        return lines.stream().filter(line -> !line.deleted()).toList();
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }
}
