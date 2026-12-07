package kr.co.unipoint.asset.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.UuidGenerator;

/**
 * 재고 실사 머리 ({@code inventory.stock_counts}, 테이블 정의서 4.5, 재고 원장 처리 규칙 12절). 범위·품목·시리얼 대조는 {@link StockCountItems}가
 * 저장한다. 단계는 준비 → 진행 중 → (차이가 있으면) 승인 대기 → 끝남이고, 끝나기 전에는 취소할 수 있다.
 */
@Entity
@Table(schema = "inventory", name = "stock_counts")
public class StockCount {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String countNo;

    @Enumerated(EnumType.STRING)
    private StockCountScopeType scopeType;

    private LocalDate baseDate;

    private UUID assigneeId;

    @Enumerated(EnumType.STRING)
    private StockCountStatus status;

    private Instant startedAt;

    private UUID approvedBy;

    private Instant approvedAt;

    private UUID adjustmentTransactionId;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    protected StockCount() {}

    /** 준비한 실사. */
    public static StockCount prepare(
            String countNo,
            StockCountScopeType scopeType,
            LocalDate baseDate,
            UUID assigneeId,
            String note,
            UUID actorId) {
        StockCount count = new StockCount();
        count.countNo = countNo;
        count.scopeType = scopeType;
        count.baseDate = baseDate;
        count.assigneeId = assigneeId;
        count.status = StockCountStatus.PREPARED;
        count.note = note == null || note.isBlank() ? null : note.strip();
        count.createdAt = Instant.now();
        count.createdBy = actorId;
        return count;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 이 단계가 아니면 400 {@code STOCK_COUNT_STATE_INVALID}({@code details.status}에 지금 단계). */
    public void checkStatus(Set<StockCountStatus> allowed) {
        if (!allowed.contains(status)) {
            throw new BusinessException(
                    ErrorCode.STOCK_COUNT_STATE_INVALID, null, null, Map.of("status", status.name()));
        }
    }

    /** 시작: 범위를 잠근다. 기준일 당일에만 시작한다(시작 시점 장부 = 기준일 장부). */
    public void start(LocalDate today, UUID actorId) {
        checkStatus(Set.of(StockCountStatus.PREPARED));
        if (!baseDate.equals(today)) {
            throw new BusinessException(
                    ErrorCode.STOCK_COUNT_STATE_INVALID,
                    "실사는 기준일에 시작합니다",
                    null,
                    Map.of("status", status.name(), "baseDate", baseDate.toString()));
        }
        this.status = StockCountStatus.IN_PROGRESS;
        this.startedAt = Instant.now();
        touch(actorId);
    }

    /** 수량을 입력했다. 품목은 따로 저장되므로 version을 올려 동시에 고친 것을 알아채게 한다. */
    public void counted(UUID actorId) {
        checkStatus(Set.of(StockCountStatus.IN_PROGRESS));
        touch(actorId);
    }

    /** 차이가 없어 승인 없이 끝낸다(#85). 잠금이 풀린다. */
    public void closeWithoutDifference(UUID actorId) {
        checkStatus(Set.of(StockCountStatus.IN_PROGRESS));
        this.status = StockCountStatus.APPROVED;
        this.approvedAt = Instant.now();
        touch(actorId);
    }

    /** 차이 승인을 요청했다. */
    public void submitForReview(UUID actorId) {
        checkStatus(Set.of(StockCountStatus.IN_PROGRESS));
        this.status = StockCountStatus.REVIEW;
        touch(actorId);
    }

    /** 차이를 반려했다. 입력한 수량은 그대로 두고 다시 센다(#61). */
    public void reject(UUID actorId) {
        checkStatus(Set.of(StockCountStatus.REVIEW));
        this.status = StockCountStatus.IN_PROGRESS;
        touch(actorId);
    }

    /** 차이를 승인했다. 조정 처리를 기록하기 전에 불러 이 실사의 잠금을 먼저 푼다. */
    public void approve(UUID actorId) {
        checkStatus(Set.of(StockCountStatus.REVIEW));
        this.status = StockCountStatus.APPROVED;
        this.approvedBy = actorId;
        this.approvedAt = Instant.now();
        touch(actorId);
    }

    /** 차이를 반영한 실사 조정 처리(INV-49). */
    public void adjustedBy(UUID transactionId) {
        this.adjustmentTransactionId = transactionId;
    }

    /** 취소. 사유는 비고 끝에 붙인다. */
    public void cancel(String reason, UUID actorId) {
        checkStatus(Set.of(StockCountStatus.PREPARED, StockCountStatus.IN_PROGRESS, StockCountStatus.REVIEW));
        String line = "[취소] " + reason.strip();
        this.note = note == null ? line : note + "\n" + line;
        this.status = StockCountStatus.CANCELLED;
        touch(actorId);
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public String countNo() {
        return countNo;
    }

    public StockCountScopeType scopeType() {
        return scopeType;
    }

    public LocalDate baseDate() {
        return baseDate;
    }

    public UUID assigneeId() {
        return assigneeId;
    }

    public StockCountStatus status() {
        return status;
    }
}
