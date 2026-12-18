package kr.co.unipoint.asset.admin.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewKind;
import org.hibernate.annotations.UuidGenerator;

/** 화면 알림 ({@code admin.notifications}, #84·#98). 지우지 않고 읽은 시각만 채운다. */
@Entity
@Table(schema = "admin", name = "notifications")
public class Notification {

    /** 승인·확인 요청이 왔다. 지정된 승인자에게 간다. 요청이 승인·반려·확인되거나 닫히면 읽음으로 바뀐다. */
    public static final String REVIEW_REQUESTED = "REVIEW_REQUESTED";

    /** 승인 요청이 반려됐다. 요청한 사람(과 함께 받을 사람)에게 간다. */
    public static final String REVIEW_REJECTED = "REVIEW_REJECTED";

    /** 승인 요청이 승인됐다. 요청한 사람(과 함께 받을 사람)에게 간다. 사후 확인은 알리지 않는다. */
    public static final String REVIEW_APPROVED = "REVIEW_APPROVED";

    /** 정합성 점검에서 새로 어긋난 것이 나왔다. {@code AUDIT_VIEW} 권한자마다 간다. */
    public static final String INTEGRITY_ALERT = "INTEGRITY_ALERT";

    /** 배정이 자동으로 풀렸다(검수 불량·불량 입고·잔량 마감, #88·INV-81). 그 배정을 만든 사람에게 간다. */
    public static final String ALLOCATION_RELEASED = "ALLOCATION_RELEASED";

    /** 보증 만료가 30일 안에 들었다(#95). {@code STOCK_OPERATE} 권한자마다 간다. */
    public static final String WARRANTY_EXPIRING = "WARRANTY_EXPIRING";

    /** 첨부 파일이 디스크에 없다(API 명세서 1.15). {@code AUDIT_VIEW} 권한자마다 간다. 대상은 그 첨부가 붙은 거래 문서. */
    public static final String ATTACHMENT_MISSING = "ATTACHMENT_MISSING";

    /** 대상 유형: 거래 문서(첨부). */
    public static final String TARGET_TRADE_DOCUMENT = "TRADE_DOCUMENT";

    /** 대상 유형: 장비(보증). */
    public static final String TARGET_EQUIPMENT = "EQUIPMENT";

    /** 대상 유형: 배정. */
    public static final String TARGET_ALLOCATION = "ALLOCATION";

    /** 대상 유형: 승인·확인 요청. */
    public static final String TARGET_REVIEW_REQUEST = "REVIEW_REQUEST";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID recipientUserId;

    private String notificationType;

    private String title;

    private String message;

    private String targetType;

    private UUID targetId;

    private Instant createdAt;

    private Instant readAt;

    protected Notification() {}

    private Notification(
            UUID recipientUserId,
            String notificationType,
            String title,
            String message,
            String targetType,
            UUID targetId) {
        this.recipientUserId = recipientUserId;
        this.notificationType = notificationType;
        this.title = title;
        this.message = message;
        this.targetType = targetType;
        this.targetId = targetId;
        this.createdAt = Instant.now();
    }

    /** 요청 알림. 승인 종류면 "승인 요청", 확인 종류면 "확인 요청"이고, 대상은 그 요청이다. */
    public static Notification reviewRequested(UUID requestId, String requestType, String summary, UUID reviewerId) {
        String title = ReviewRequest.kindOf(requestType) == ReviewKind.APPROVAL ? "승인 요청이 왔습니다" : "확인 요청이 왔습니다";
        return new Notification(reviewerId, REVIEW_REQUESTED, title, summary, TARGET_REVIEW_REQUEST, requestId);
    }

    /** 정합성 점검 알림. 대상은 없고 화면은 점검 결과 목록을 연다. */
    public static Notification integrityAlert(UUID recipient, long newCount, long openCount) {
        return new Notification(
                recipient,
                INTEGRITY_ALERT,
                "정합성 점검에서 어긋난 것이 나왔습니다",
                "새로 걸린 것 " + newCount + "건, 해결되지 않은 것 " + openCount + "건",
                null,
                null);
    }

    /** 배정 자동 해제 알림. 대상은 그 배정이다. */
    public static Notification allocationReleased(UUID recipient, UUID allocationId, String message) {
        return new Notification(
                recipient, ALLOCATION_RELEASED, "배정이 자동으로 풀렸습니다", message, TARGET_ALLOCATION, allocationId);
    }

    /** 첨부 파일 없음 알림. 대상은 그 첨부가 붙은 거래 문서다. */
    public static Notification attachmentMissing(UUID recipient, UUID documentId, String message) {
        return new Notification(
                recipient, ATTACHMENT_MISSING, "첨부 파일이 서버에 없습니다", message, TARGET_TRADE_DOCUMENT, documentId);
    }

    /** 보증 만료 알림. 한 대면 대상은 그 장비, 여러 대면 대상 없이 보증 목록을 연다. */
    public static Notification warrantyExpiring(UUID recipient, UUID equipmentId, int count, String message) {
        return new Notification(
                recipient,
                WARRANTY_EXPIRING,
                count == 1 ? "보증 만료가 다가옵니다" : "보증 만료가 다가오는 장비가 " + count + "대 있습니다",
                message,
                equipmentId == null ? null : TARGET_EQUIPMENT,
                equipmentId);
    }

    /**
     * 반려 알림. 요청 요약과 반려 사유를 보인다. 요청한 사람에게는 그 요청을, 함께 받는 사람(실사 담당자)에게는 대상 자체(실사)를 가리킨다. 함께 받는 사람은
     * 요청 상세를 열 수 없을 수 있어서다.
     */
    public static Notification reviewRejected(ReviewRequest request, UUID recipient) {
        boolean requester = recipient.equals(request.requestedBy());
        return new Notification(
                recipient,
                REVIEW_REJECTED,
                "승인 요청이 반려되었습니다",
                summaryLine(request) + "반려 사유: " + request.decisionReason(),
                requester ? TARGET_REVIEW_REQUEST : request.targetType(),
                requester ? request.id() : request.targetId());
    }

    /** 승인 알림. 요청 요약(과 승인 의견)을 보이고, 대상은 승인으로 반영된 대상 자체다. */
    public static Notification reviewApproved(ReviewRequest request, UUID recipient) {
        String opinion = request.decisionReason() == null ? "" : "승인 의견: " + request.decisionReason();
        String message = (summaryLine(request) + opinion).strip();
        return new Notification(
                recipient,
                REVIEW_APPROVED,
                "승인 요청이 승인되었습니다",
                message.isEmpty() ? null : message,
                request.targetType(),
                request.targetId());
    }

    private static String summaryLine(ReviewRequest request) {
        return request.summary() == null ? "" : request.summary() + "\n";
    }
}
