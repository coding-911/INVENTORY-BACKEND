package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.user.api.Approvers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link ReviewRequests} 구현. 요청을 넣으면 승인자에게 요청 알림을 남긴다. 확인 요청은 대기 중인 요청이 없을 때만 넣는다. */
@Component
class JdbcReviewRequests implements ReviewRequests {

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
        jdbc.sql("""
                        UPDATE admin.review_requests
                        SET status = 'REJECTED', decided_by = :actorId, decided_at = now(), decision_reason = :reason,
                            version = version + 1
                        WHERE request_type = :requestType AND target_type = :targetType
                          AND target_id = :targetId AND status = 'PENDING'
                        """)
                .param("requestType", requestType)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("reason", reason)
                .param("actorId", actorId)
                .update();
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
