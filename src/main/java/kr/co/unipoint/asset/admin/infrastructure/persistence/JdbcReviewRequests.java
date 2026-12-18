package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.admin.api.ReviewStatus;
import kr.co.unipoint.asset.admin.api.ReviewSummary;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import kr.co.unipoint.asset.admin.domain.ReviewRequest;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.user.api.Approvers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link ReviewRequests} 구현. 요청을 넣으면 승인자에게 요청 알림을 남긴다. 확인 요청은 대기 중인 요청이 없을 때만 넣는다. 대상별 최근 요청을 읽는다. */
@Component
class JdbcReviewRequests implements ReviewRequests {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcClient jdbc;
    private final Approvers approvers;
    private final NotificationRepository notifications;

    JdbcReviewRequests(JdbcClient jdbc, Approvers approvers, NotificationRepository notifications) {
        this.jdbc = jdbc;
        this.approvers = approvers;
        this.notifications = notifications;
    }

    @Override
    public void checkReviewer(UUID reviewerId) {
        if (reviewerId == null) {
            throw BusinessException.invalidField("reviewerId", "REQUIRED", "승인자를 골라 주세요");
        }
        if (!approvers.isApprover(reviewerId)) {
            throw BusinessException.invalidField("reviewerId", "NOT_APPROVER", "승인 권한(APPROVE)이 있는 사용 중인 계정을 골라 주세요");
        }
    }

    @Override
    public UUID requestCheck(
            String requestType, String targetType, UUID targetId, String summary, UUID reviewerId, UUID actorId) {
        return jdbc.sql("""
                        SELECT id FROM admin.review_requests
                        WHERE request_type = :requestType AND target_type = :targetType
                          AND target_id = :targetId AND status = 'PENDING'
                        """)
                .param("requestType", requestType)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .query(UUID.class)
                .optional()
                .orElseGet(() -> insert(requestType, targetType, targetId, summary, reviewerId, null, actorId));
    }

    @Override
    public UUID requestApproval(
            String requestType,
            String targetType,
            UUID targetId,
            String summary,
            UUID reviewerId,
            UUID alsoNotifyUserId,
            UUID actorId) {
        return insert(requestType, targetType, targetId, summary, reviewerId, alsoNotifyUserId, actorId);
    }

    @Override
    public void withdraw(String requestType, String targetType, UUID targetId, String reason, UUID actorId) {
        List<UUID> closed = jdbc.sql("""
                        UPDATE admin.review_requests
                        SET status = 'REJECTED', decided_by = :actorId, decided_at = now(), decision_reason = :reason,
                            version = version + 1
                        WHERE request_type = :requestType AND target_type = :targetType
                          AND target_id = :targetId AND status = 'PENDING'
                        RETURNING id
                        """)
                .param("requestType", requestType)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("reason", reason)
                .param("actorId", actorId)
                .query(UUID.class)
                .list();
        if (!closed.isEmpty()) {
            notifications.markReviewRequestedRead(closed);
        }
    }

    /** 대상 조건은 {@code ix_review_requests_target_id}를 쓴다. 사람 이름은 user 모듈 테이블을 JOIN한다(삭제된 계정 이름도 보인다). */
    @Override
    public List<ReviewSummary> latestByTarget(String targetType, UUID targetId) {
        return jdbc.sql("""
                        SELECT latest.*, rq.name AS requested_by_name, rv.name AS reviewer_name, dc.name AS decided_by_name
                        FROM (
                            SELECT DISTINCT ON (r.request_type)
                                   r.id, r.request_type, r.status, r.requested_by, r.requested_at, r.reviewer_id,
                                   r.decided_by, r.decided_at, r.decision_reason
                            FROM admin.review_requests r
                            WHERE r.target_id = :targetId AND r.target_type = :targetType
                            ORDER BY r.request_type, r.requested_at DESC, r.id DESC
                        ) latest
                        LEFT JOIN auth.users rq ON rq.id = latest.requested_by
                        LEFT JOIN auth.users rv ON rv.id = latest.reviewer_id
                        LEFT JOIN auth.users dc ON dc.id = latest.decided_by
                        ORDER BY latest.requested_at DESC, latest.id DESC
                        """)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .query(JdbcReviewRequests::summary)
                .list();
    }

    private static ReviewSummary summary(ResultSet rs, int rowNum) throws SQLException {
        String requestType = rs.getString("request_type");
        return new ReviewSummary(
                rs.getObject("id", UUID.class),
                requestType,
                ReviewRequest.kindOf(requestType),
                ReviewStatus.valueOf(rs.getString("status")),
                user(rs, "requested_by", "requested_by_name"),
                seoul(rs.getObject("requested_at", OffsetDateTime.class)),
                user(rs, "reviewer_id", "reviewer_name"),
                user(rs, "decided_by", "decided_by_name"),
                seoul(rs.getObject("decided_at", OffsetDateTime.class)),
                rs.getString("decision_reason"));
    }

    private static ReviewSummary.UserRef user(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new ReviewSummary.UserRef(id, rs.getString(nameColumn));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    private UUID insert(
            String requestType,
            String targetType,
            UUID targetId,
            String summary,
            UUID reviewerId,
            UUID alsoNotifyUserId,
            UUID actorId) {
        UUID id = jdbc.sql("""
                        INSERT INTO admin.review_requests
                            (request_type, target_type, target_id, summary, reviewer_id, also_notify_user_id, requested_by)
                        VALUES (:requestType, :targetType, :targetId, :summary, :reviewerId, :alsoNotifyUserId, :actorId)
                        RETURNING id
                        """)
                .param("requestType", requestType)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("summary", summary)
                .param("reviewerId", reviewerId)
                .param("alsoNotifyUserId", alsoNotifyUserId)
                .param("actorId", actorId)
                .query(UUID.class)
                .single();
        notifications.save(Notification.reviewRequested(id, requestType, summary, reviewerId));
        return id;
    }
}
