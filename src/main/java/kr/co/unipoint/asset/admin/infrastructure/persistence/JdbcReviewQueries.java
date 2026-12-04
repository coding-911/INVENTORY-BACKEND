package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;
import kr.co.unipoint.asset.admin.application.AdminRefs.UserRef;
import kr.co.unipoint.asset.admin.application.ReviewFilter;
import kr.co.unipoint.asset.admin.application.ReviewQueries;
import kr.co.unipoint.asset.admin.application.ReviewView;
import kr.co.unipoint.asset.admin.domain.ReviewKind;
import kr.co.unipoint.asset.admin.domain.ReviewRequest;
import kr.co.unipoint.asset.admin.domain.ReviewStatus;
import kr.co.unipoint.asset.common.api.SortColumns;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 대기함의 {@code admin.review_requests} 읽기. 사람 이름은 의존이 허용된 user 모듈 테이블을 JOIN한다(삭제된 계정 이름도 보인다). 상태·종류 조건은
 * {@code ix_review_requests_status_request_type}, 승인자 조건은 {@code ix_review_requests_reviewer_id_status}를 쓴다.
 */
@Component
class JdbcReviewQueries implements ReviewQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String SELECT = """
            SELECT r.id, r.request_type, r.target_type, r.target_id, r.status, r.summary,
                   r.requested_by, rq.name AS requested_by_name, r.requested_at,
                   r.reviewer_id, rv.name AS reviewer_name,
                   r.decided_by, dc.name AS decided_by_name, r.decided_at, r.decision_reason, r.version
            """;

    private static final String FROM = """
            FROM admin.review_requests r
            LEFT JOIN auth.users rq ON rq.id = r.requested_by
            LEFT JOIN auth.users rv ON rv.id = r.reviewer_id
            LEFT JOIN auth.users dc ON dc.id = r.decided_by
            WHERE TRUE
            """;

    /** 대기함 목록에서 정렬할 수 있는 항목. */
    static final SortColumns SORT =
            new SortColumns(Map.of("requestedAt", "r.requested_at", "decidedAt", "r.decided_at"), "r.id");

    private final JdbcClient jdbc;

    JdbcReviewQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<ReviewView> findPage(ReviewFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (!filter.statuses().isEmpty()) {
            conditions.add("r.status IN (:statuses)");
            params.put("statuses", filter.statuses().stream().map(Enum::name).toList());
        }
        if (filter.kind() != null) {
            conditions.add(
                    filter.kind() == ReviewKind.APPROVAL
                            ? "r.request_type IN (:approvalTypes)"
                            : "r.request_type NOT IN (:approvalTypes)");
            params.put("approvalTypes", List.copyOf(ReviewRequest.APPROVAL_TYPES));
        }
        if (filter.requestType() != null) {
            conditions.add("r.request_type = :requestType");
            params.put("requestType", filter.requestType());
        }
        if (filter.requestedBy() != null) {
            conditions.add("r.requested_by = :requestedBy");
            params.put("requestedBy", filter.requestedBy());
        }
        if (filter.reviewer() != null) {
            conditions.add("r.reviewer_id = :reviewer");
            params.put("reviewer", filter.reviewer());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy = SORT.orderBy(pageable.getSort());

        long total = jdbc.sql("SELECT count(*) " + FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        List<ReviewView> items = total == 0
                ? List.of()
                : jdbc.sql(SELECT + FROM + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcReviewQueries::review)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<ReviewView> findById(UUID id) {
        return jdbc.sql(SELECT + FROM + "AND r.id = :id")
                .param("id", id)
                .query(JdbcReviewQueries::review)
                .optional();
    }

    private static ReviewView review(ResultSet rs, int rowNum) throws SQLException {
        String requestType = rs.getString("request_type");
        UUID decidedBy = rs.getObject("decided_by", UUID.class);
        UUID reviewer = rs.getObject("reviewer_id", UUID.class);
        return new ReviewView(
                rs.getObject("id", UUID.class),
                requestType,
                ReviewRequest.kindOf(requestType),
                new TargetRef(rs.getString("target_type"), rs.getObject("target_id", UUID.class)),
                ReviewStatus.valueOf(rs.getString("status")),
                rs.getString("summary"),
                new UserRef(rs.getObject("requested_by", UUID.class), rs.getString("requested_by_name")),
                seoul(rs.getObject("requested_at", OffsetDateTime.class)),
                reviewer == null ? null : new UserRef(reviewer, rs.getString("reviewer_name")),
                decidedBy == null ? null : new UserRef(decidedBy, rs.getString("decided_by_name")),
                seoul(rs.getObject("decided_at", OffsetDateTime.class)),
                rs.getString("decision_reason"),
                rs.getInt("version"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
