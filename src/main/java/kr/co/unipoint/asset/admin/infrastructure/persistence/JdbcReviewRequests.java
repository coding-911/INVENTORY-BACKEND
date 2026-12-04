package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.user.api.Approvers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link ReviewRequests} 구현. 대기 중인 요청이 없을 때만 넣고, 넣으면 승인자에게 요청 알림을 남긴다. */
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
                .orElseGet(() -> {
                    UUID id = jdbc.sql("""
                                    INSERT INTO admin.review_requests
                                        (request_type, target_type, target_id, summary, reviewer_id, requested_by)
                                    VALUES (:requestType, :targetType, :targetId, :summary, :reviewerId, :actorId)
                                    RETURNING id
                                    """)
                            .param("requestType", requestType)
                            .param("targetType", targetType)
                            .param("targetId", targetId)
                            .param("summary", summary)
                            .param("reviewerId", reviewerId)
                            .param("actorId", actorId)
                            .query(UUID.class)
                            .single();
                    notifications.save(Notification.reviewRequested(id, requestType, summary, reviewerId));
                    return id;
                });
    }
}
