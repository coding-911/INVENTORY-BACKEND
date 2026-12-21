package kr.co.unipoint.asset.admin.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewKind;
import kr.co.unipoint.asset.admin.api.ReviewStatus;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;

/**
 * 승인·확인 요청 처리용 ({@code admin.review_requests}, 확정 사항 #84). 만들기는 다른 모듈이 api {@code ReviewRequests}로 한다. 승인 종류는
 * 승인·반려·거둠으로만, 확인 종류는 확인으로만 끝난다(INV-77).
 */
@Entity
@Table(schema = "admin", name = "review_requests")
public class ReviewRequest {

    /** 승인 종류: 처리 전에 승인을 받는다. 나머지는 확인 종류(이미 반영된 처리를 나중에 확인한다). */
    public static final Set<String> APPROVAL_TYPES =
            Set.of("DISPOSAL", "LOAN_OUT", "EQUIVALENT_SETTLEMENT", "COUNT_DIFFERENCE");

    @Id
    private UUID id;

    private String requestType;

    private String targetType;

    private UUID targetId;

    @Enumerated(EnumType.STRING)
    private ReviewStatus status;

    private String summary;

    private UUID requestedBy;

    private Instant requestedAt;

    private UUID alsoNotifyUserId;

    private UUID decidedBy;

    private Instant decidedAt;

    private String decisionReason;

    @Version
    private int version;

    protected ReviewRequest() {}

    /** 요청 종류로 정해지는 처리 방식. */
    public static ReviewKind kindOf(String requestType) {
        return APPROVAL_TYPES.contains(requestType) ? ReviewKind.APPROVAL : ReviewKind.CONFIRM;
    }

    /** @param reason 승인 의견. 비어도 된다 */
    public void approve(int expectedVersion, String reason, UUID actorId) {
        decide(ReviewKind.APPROVAL, expectedVersion);
        finish(ReviewStatus.APPROVED, reason, actorId);
    }

    /** @param reason 반려 사유. 비어 있지 않음 */
    public void reject(int expectedVersion, String reason, UUID actorId) {
        decide(ReviewKind.APPROVAL, expectedVersion);
        finish(ReviewStatus.REJECTED, reason, actorId);
    }

    /**
     * 요청자가 대기 중인 승인 요청을 거둔다(INV-62). 확인 종류는 이미 반영된 처리라 거둘 수 없다.
     *
     * @param reason 거둔 사유. 비어도 된다
     */
    public void withdraw(int expectedVersion, String reason, UUID actorId) {
        decide(ReviewKind.APPROVAL, expectedVersion);
        finish(ReviewStatus.WITHDRAWN, reason, actorId);
    }

    /** 이미 반영된 처리를 봤다는 표시만 한다. */
    public void confirm(int expectedVersion, String note, UUID actorId) {
        decide(ReviewKind.CONFIRM, expectedVersion);
        finish(ReviewStatus.CONFIRMED, note, actorId);
    }

    /** 종류 → 대기 중인지 → version 순서로 본다. 이미 처리된 요청은 version이 달라도 {@code REVIEW_ALREADY_DECIDED}로 알린다. */
    private void decide(ReviewKind expected, int expectedVersion) {
        if (kindOf(requestType) != expected) {
            throw new BusinessException(
                    ErrorCode.REVIEW_KIND_MISMATCH,
                    null,
                    "INV-77",
                    Map.of("kind", kindOf(requestType).name()));
        }
        if (status != ReviewStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.REVIEW_ALREADY_DECIDED, null, "INV-77", Map.of("status", status.name()));
        }
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    private void finish(ReviewStatus decided, String reason, UUID actorId) {
        this.status = decided;
        this.decisionReason = reason == null || reason.isBlank() ? null : reason.strip();
        this.decidedBy = actorId;
        this.decidedAt = Instant.now();
    }

    public UUID id() {
        return id;
    }

    public String requestType() {
        return requestType;
    }

    public String targetType() {
        return targetType;
    }

    public UUID targetId() {
        return targetId;
    }

    public String summary() {
        return summary;
    }

    public UUID requestedBy() {
        return requestedBy;
    }

    public String decisionReason() {
        return decisionReason;
    }

    /** 반려 알림을 요청자와 함께 받을 사람(실사 차이는 실사 담당자). 없으면 null. */
    public UUID alsoNotifyUserId() {
        return alsoNotifyUserId;
    }
}
