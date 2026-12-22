package kr.co.unipoint.asset.loan.domain;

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
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/**
 * 대차 문서(차입·대여) 쓰기용 ({@code loan.loan_documents}, 테이블 정의서 5.9). 품목({@link LoanLine})을 함께 저장한다. 화면 조회는 application의
 * {@code LoanQueries}. 무엇을 고칠 수 있는지는 서비스가 본다.
 */
@Entity
@Table(schema = "loan", name = "loan_documents")
@SQLRestriction("deleted_at IS NULL")
public class LoanDocument {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String loanNo;

    @Enumerated(EnumType.STRING)
    private LoanDirection direction;

    private UUID partnerId;

    private UUID projectId;

    @Enumerated(EnumType.STRING)
    private SettlementMethod settlementMethod;

    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    private LoanStatus status;

    private UUID approvedBy;

    private Instant approvedAt;

    @Enumerated(EnumType.STRING)
    private LoanApprovalStatus approvalStatus;

    private boolean preCutover;

    private UUID convertedTradeDocumentId;

    @JdbcTypeCode(SqlTypes.JSON)
    private String pendingSettlement;

    private String note;

    @OneToMany(cascade = CascadeType.ALL)
    @JoinColumn(name = "loan_id", nullable = false, updatable = false)
    @OrderBy("lineNo")
    private List<LoanLine> lines = new ArrayList<>();

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected LoanDocument() {}

    /**
     * 진행 중(OPEN)으로 만든다. 대여는 승인 대기(INV-41), 기준일 전 대차와 차입은 승인이 없다. 품목은 {@link #addLine}으로 더한다. 재고는 바뀌지 않는다.
     */
    public static LoanDocument create(
            String loanNo,
            LoanDirection direction,
            UUID partnerId,
            UUID projectId,
            SettlementMethod settlementMethod,
            LocalDate dueDate,
            boolean preCutover,
            String note,
            UUID actorId) {
        LoanDocument document = new LoanDocument();
        document.loanNo = loanNo;
        document.direction = direction;
        document.partnerId = partnerId;
        document.projectId = projectId;
        document.settlementMethod = settlementMethod;
        document.dueDate = dueDate;
        document.preCutover = preCutover;
        document.note = blankToNull(note);
        document.status = LoanStatus.OPEN;
        document.approvalStatus = document.needsApproval() ? LoanApprovalStatus.PENDING : null;
        document.createdAt = Instant.now();
        document.createdBy = actorId;
        return document;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 대여이면서 기준일 전 대차가 아니면 대여 출고 전에 승인을 받는다(INV-41). */
    public boolean needsApproval() {
        return direction == LoanDirection.OUT && !preCutover;
    }

    public void changeHeader(UUID partnerId, UUID projectId, String note, UUID actorId) {
        this.partnerId = partnerId;
        this.projectId = projectId;
        this.note = blankToNull(note);
        touch(actorId);
    }

    /**
     * 줄 번호는 뺀 줄까지 포함한 최대 + 1을 서비스가 준다({@code LoanDocumentRepository.maxLineNo}). 고친 시각은 남기지 않는다(수정은 {@link
     * #changeHeader}가 남긴다).
     */
    public LoanLine addLine(int lineNo, LoanLineFields fields) {
        LoanLine line = LoanLine.create(lineNo, fields);
        lines.add(line);
        return line;
    }

    public void changeLine(LoanLine line, LoanLineFields fields, UUID actorId) {
        line.change(fields);
        touch(actorId);
    }

    /** 줄을 지우지 않고 뺀 것으로 표시한다(변경 이력이 줄을 가리킨다). */
    public void removeLine(LoanLine line, UUID actorId) {
        line.delete(actorId);
        touch(actorId);
    }

    /** 정산 방식을 바꾼다(13.9). 검사는 서비스가 한다. */
    public void changeSettlementMethod(SettlementMethod value, UUID actorId) {
        this.settlementMethod = value;
        touch(actorId);
    }

    public void changeDueDate(LocalDate value, UUID actorId) {
        this.dueDate = value;
        touch(actorId);
    }

    /** 승인 요청을 올렸다. 승인했던 것도 다시 받는다(내용이 바뀜). */
    public void requestApproval(UUID actorId) {
        this.approvalStatus = LoanApprovalStatus.PENDING;
        this.approvedBy = null;
        this.approvedAt = null;
        touch(actorId);
    }

    /** 대기 중인 승인 요청을 닫았다(요청자가 거둠·삭제). 다시 요청해야 한다. */
    public void withdrawApproval(UUID actorId) {
        this.approvalStatus = LoanApprovalStatus.REQUIRED;
        touch(actorId);
    }

    public void approve(UUID actorId) {
        this.approvalStatus = LoanApprovalStatus.APPROVED;
        this.approvedBy = actorId;
        this.approvedAt = Instant.now();
        touch(actorId);
    }

    public void reject(UUID actorId) {
        this.approvalStatus = LoanApprovalStatus.REJECTED;
        touch(actorId);
    }

    /** 품목의 받은·내보낸 수량을 바꾼다(받기·내보내기·그 취소). 문서 version은 그대로다(문서 수정과 다투지 않는다). */
    public void move(LoanLine line, int delta) {
        line.move(delta);
    }

    /**
     * 품목의 정산 수량을 바꾸고(정산·그 취소) 모든 품목을 정산했으면 정산 완료, 아니면 진행 중으로 둔다. 남은 수량 검사는 서비스가 한다.
     */
    public void settle(LoanLine line, int delta, UUID actorId) {
        line.settle(delta);
        refreshStatus(actorId);
    }

    /** 품목 수량을 줄이거나 품목을 뺀 뒤에도 부른다: 남은 품목을 모두 정산했으면 정산 완료, 아니면 진행 중. */
    public void refreshStatus(UUID actorId) {
        LoanStatus next = lines().stream().allMatch(LoanLine::settled) ? LoanStatus.SETTLED : LoanStatus.OPEN;
        if (next != status) {
            this.status = next;
            touch(actorId);
        }
    }

    /** ② 전환 정산의 거래 문서(차입은 매입, 대여는 매출)를 잇는다. 한 대차 문서에 하나다. */
    public void linkConversion(UUID tradeDocumentId, UUID actorId) {
        if (convertedTradeDocumentId == null) {
            this.convertedTradeDocumentId = tradeDocumentId;
            touch(actorId);
        }
    }

    /** 전환 정산을 모두 취소해 거래 문서와의 연결을 푼다. 다른 문서로 다시 전환할 수 있다. */
    public void unlinkConversion(UUID actorId) {
        this.convertedTradeDocumentId = null;
        touch(actorId);
    }

    /** 동급 모델 정산 요청(JSON)을 승인 대기로 둔다. 이미 대기 중인 요청이 있으면 {@code LOAN_STATE_INVALID}는 서비스가 먼저 본다. */
    public void holdSettlement(String request, UUID actorId) {
        this.pendingSettlement = request;
        touch(actorId);
    }

    /** 승인·반려한 동급 모델 정산 요청을 비운다. */
    public void releaseSettlement(UUID actorId) {
        this.pendingSettlement = null;
        touch(actorId);
    }

    /** 승인 대기 중인 동급 모델 정산 요청(JSON). 없으면 null. */
    public String pendingSettlement() {
        return pendingSettlement;
    }

    /** ② 전환 정산의 거래 문서. 아직 전환하지 않았으면 null. */
    public UUID convertedTradeDocumentId() {
        return convertedTradeDocumentId;
    }

    /** 빼지 않은 줄 중 그 id. 없으면 빈 값. */
    public Optional<LoanLine> line(UUID lineId) {
        return lines().stream().filter(line -> line.id().equals(lineId)).findFirst();
    }

    /** 소프트 삭제. 복구는 저장소의 {@code restore}(삭제된 행은 엔티티로 읽지 않는다). 지울 수 있는지는 서비스가 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    /** 받았거나 내보냈거나 정산한 품목이 있는지. */
    public boolean hasMovement() {
        return lines().stream().anyMatch(LoanLine::hasMovement);
    }

    public UUID id() {
        return id;
    }

    public String loanNo() {
        return loanNo;
    }

    public LoanDirection direction() {
        return direction;
    }

    public UUID partnerId() {
        return partnerId;
    }

    public UUID projectId() {
        return projectId;
    }

    public SettlementMethod settlementMethod() {
        return settlementMethod;
    }

    public boolean preCutover() {
        return preCutover;
    }

    public LocalDate dueDate() {
        return dueDate;
    }

    public LoanStatus status() {
        return status;
    }

    public LoanApprovalStatus approvalStatus() {
        return approvalStatus;
    }

    public String note() {
        return note;
    }

    /** 빼지 않은 줄. */
    public List<LoanLine> lines() {
        return lines.stream().filter(line -> !line.deleted()).toList();
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }
}
