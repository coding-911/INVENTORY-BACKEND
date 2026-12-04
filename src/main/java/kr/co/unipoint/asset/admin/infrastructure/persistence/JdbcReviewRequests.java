package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link ReviewRequests} 구현. 대기 중인 요청이 없을 때만 넣는다. */
@Component
class JdbcReviewRequests implements ReviewRequests {

    private final JdbcClient jdbc;

    JdbcReviewRequests(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UUID requestCheck(String requestType, String targetType, UUID targetId, String summary, UUID actorId) {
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
                .orElseGet(() -> jdbc.sql("""
                                INSERT INTO admin.review_requests (request_type, target_type, target_id, summary, requested_by)
                                VALUES (:requestType, :targetType, :targetId, :summary, :actorId)
                                RETURNING id
                                """)
                        .param("requestType", requestType)
                        .param("targetType", targetType)
                        .param("targetId", targetId)
                        .param("summary", summary)
                        .param("actorId", actorId)
                        .query(UUID.class)
                        .single());
    }
}
