package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.project.application.ProjectFilter;
import kr.co.unipoint.asset.project.application.ProjectQueries;
import kr.co.unipoint.asset.project.application.ProjectView;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.domain.Project;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 프로젝트 화면의 {@code project.projects} 읽기 (테이블 정의서 5.3). 고객사 이름은 {@code partner.partners}를 JOIN한다(삭제된 거래처 이름도
 * 보인다). 프로젝트는 연 수백 건 규모라 검색어(부분 일치)는 인덱스 없이 훑는다. 구분 조건은 {@code ix_trade_documents_project_id}로 찾는다.
 */
@Component
class JdbcProjectQueries implements ProjectQueries {

    @Override
    public Map<UUID, String> labels(Collection<UUID> ids) {
        return jdbc
                .sql("SELECT id, project_code || ' ' || project_name AS label FROM project.projects WHERE id IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getObject("id", UUID.class), rs.getString("label")))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String COLUMNS = """
            SELECT p.id, p.project_code, p.project_name, p.customer_partner_id, c.partner_name AS customer_name,
                   p.status, p.note, p.created_at, p.updated_at, p.version
            FROM project.projects p
            LEFT JOIN partner.partners c ON c.id = p.customer_partner_id
            WHERE p.deleted_at IS NULL
            """;

    /** 프로젝트 목록에서 정렬할 수 있는 항목 (API 목록 "프로젝트 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "projectCode", "p.project_code",
                    "projectName", "p.project_name",
                    "createdAt", "p.created_at"),
            "p.id");

    private final JdbcClient jdbc;

    JdbcProjectQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<ProjectView> findPage(ProjectFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.keyword() != null) {
            conditions.add("(p.project_name ILIKE :pattern ESCAPE '\\' OR p.project_code ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
            params.put("exact", filter.keyword());
        }
        if (filter.customerId() != null) {
            conditions.add("p.customer_partner_id = :customerId");
            params.put("customerId", filter.customerId());
        }
        if (filter.partnerId() != null) {
            conditions.add("(p.customer_partner_id = :partnerId OR EXISTS (SELECT 1 FROM project.trade_documents d"
                    + " WHERE d.project_id = p.id AND d.deleted_at IS NULL AND d.partner_id = :partnerId))");
            params.put("partnerId", filter.partnerId());
        }
        if (filter.tradeType() != null) {
            conditions.add("EXISTS (SELECT 1 FROM project.trade_documents d WHERE d.project_id = p.id"
                    + " AND d.deleted_at IS NULL AND d.status <> 'CANCELLED' AND d.trade_type = :tradeType)");
            params.put("tradeType", filter.tradeType().name());
        }
        if (!filter.statuses().isEmpty()) {
            conditions.add("p.status IN (:statuses)");
            params.put(
                    "statuses",
                    filter.statuses().stream().map(ProjectStatus::name).toList());
        }
        if (!filter.includeStock()) {
            conditions.add("p.project_code <> :stockCode");
            params.put("stockCode", Project.STOCK_CODE);
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy = SORT.orderBy(
                pageable.getSort(),
                filter.keyword() == null
                        ? null
                        : "(lower(p.project_code) = lower(:exact) OR lower(p.project_name) = lower(:exact)"
                                + " OR lower(p.project_code || ' ' || p.project_name) = lower(:exact))");

        long total = jdbc.sql("SELECT count(*) FROM project.projects p WHERE p.deleted_at IS NULL\n" + where)
                .params(params)
                .query(Long.class)
                .single();
        List<ProjectView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcProjectQueries::project)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<ProjectView> findById(UUID id) {
        return jdbc.sql(COLUMNS + "AND p.id = :id")
                .param("id", id)
                .query(JdbcProjectQueries::project)
                .optional();
    }

    @Override
    public List<ProjectView.DocumentSummary> findRecentDocuments(UUID projectId, int limit) {
        return jdbc.sql("""
                        SELECT d.id, d.trade_type, d.partner_id, pa.partner_name, d.document_no, d.document_date, d.status
                        FROM project.trade_documents d
                        JOIN partner.partners pa ON pa.id = d.partner_id
                        WHERE d.project_id = :projectId AND d.deleted_at IS NULL
                        ORDER BY d.document_date DESC, d.id DESC
                        LIMIT :limit
                        """)
                .param("projectId", projectId)
                .param("limit", limit)
                .query((rs, rowNum) -> new ProjectView.DocumentSummary(
                        rs.getObject("id", UUID.class),
                        TradeType.valueOf(rs.getString("trade_type")),
                        new PartnerRef(rs.getObject("partner_id", UUID.class), rs.getString("partner_name")),
                        rs.getString("document_no"),
                        rs.getObject("document_date", LocalDate.class),
                        TradeDocumentStatus.valueOf(rs.getString("status"))))
                .list();
    }

    @Override
    public int countDocuments(UUID projectId) {
        return jdbc.sql(
                        "SELECT count(*) FROM project.trade_documents WHERE project_id = :projectId AND deleted_at IS NULL")
                .param("projectId", projectId)
                .query(Integer.class)
                .single();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static ProjectView project(ResultSet rs, int rowNum) throws SQLException {
        UUID customerId = rs.getObject("customer_partner_id", UUID.class);
        String code = rs.getString("project_code");
        return new ProjectView(
                rs.getObject("id", UUID.class),
                code,
                rs.getString("project_name"),
                customerId == null ? null : new PartnerRef(customerId, rs.getString("customer_name")),
                ProjectStatus.valueOf(rs.getString("status")),
                Project.STOCK_CODE.equals(code),
                rs.getString("note"),
                null,
                null,
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
