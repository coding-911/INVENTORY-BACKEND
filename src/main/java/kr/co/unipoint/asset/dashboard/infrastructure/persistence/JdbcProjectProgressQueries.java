package kr.co.unipoint.asset.dashboard.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressQueries;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressAllocation;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressDocument;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressItem;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressProduct;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressProject;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressPurchase;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView.ProgressSales;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link ProjectProgressQueries}의 JdbcClient 구현. 프로젝트 하나의 문서·품목은 {@code ix_trade_documents_project_id} → {@code
 * ix_trade_lines_document_id}로, 배정은 {@code ix_allocations_project_id}로 찾는다. 제품별 합계는 거래 품목과 배정을 제품으로 FULL JOIN한
 * SQL 하나로 낸다.
 */
@Component
class JdbcProjectProgressQueries implements ProjectProgressQueries {

    /** 숫자에 넣는 문서: 확정·완료, 삭제 제외(Q2: 작성 중 문서는 수만 센다). */
    private static final String COUNTED =
            "d.project_id = :id AND d.deleted_at IS NULL" + " AND d.status IN ('CONFIRMED', 'COMPLETED')";

    /** 문서별 합을 주는 문서 수. 프로젝트 상세가 보이는 문서(문서일 최신 20건)를 모두 덮는다. */
    private static final int RECENT_DOCUMENTS = 20;

    private final JdbcClient jdbc;

    JdbcProjectProgressQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 문서·품목·배정이 같은 시점을 보도록 한 스냅숏에서 읽는다. */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<ProjectProgressView> find(UUID projectId) {
        return jdbc.sql("""
                        SELECT p.id, p.project_code, p.project_name, p.project_code = 'STOCK' AS stock,
                               (SELECT count(*) FROM project.trade_documents d
                                WHERE d.project_id = p.id AND d.deleted_at IS NULL AND d.status = 'DRAFT') AS drafts
                        FROM project.projects p
                        WHERE p.id = :id AND p.deleted_at IS NULL
                        """)
                .param("id", projectId)
                .query((rs, n) -> new ProjectProgressView(
                        new ProgressProject(
                                rs.getObject("id", UUID.class),
                                rs.getString("project_code"),
                                rs.getString("project_name"),
                                rs.getBoolean("stock")),
                        rs.getInt("drafts"),
                        null,
                        null))
                .optional()
                .map(v -> new ProjectProgressView(
                        v.project(), v.draftDocumentCount(), documents(projectId), items(projectId)));
    }

    private List<ProgressDocument> documents(UUID projectId) {
        return jdbc.sql("""
                        SELECT d.id, coalesce(sum(l.quantity - l.closed_quantity), 0) AS quantity,
                               coalesce(sum(l.opening_fulfilled_quantity + l.fulfilled_quantity), 0) AS fulfilled
                        FROM project.trade_documents d
                        LEFT JOIN project.trade_lines l ON l.document_id = d.id AND l.deleted_at IS NULL
                        WHERE %s
                        GROUP BY d.id, d.document_date
                        ORDER BY d.document_date DESC, d.id DESC
                        LIMIT :limit
                        """.formatted(COUNTED))
                .param("id", projectId)
                .param("limit", RECENT_DOCUMENTS)
                .query((rs, n) -> new ProgressDocument(
                        rs.getObject("id", UUID.class), rs.getInt("quantity"), rs.getInt("fulfilled")))
                .list();
    }

    private List<ProgressItem> items(UUID projectId) {
        return jdbc.sql("""
                        WITH lines AS (
                            SELECT l.product_id, d.trade_type = 'SALES' AS sales, l.route = 'DIRECT' AS direct,
                                   l.quantity - l.closed_quantity AS ordered,
                                   l.opening_fulfilled_quantity + l.fulfilled_quantity AS fulfilled,
                                   l.quantity - l.opening_fulfilled_quantity - l.fulfilled_quantity - l.closed_quantity
                                       AS remaining
                            FROM project.trade_documents d
                            JOIN project.trade_lines l ON l.document_id = d.id AND l.deleted_at IS NULL
                            WHERE %s),
                        trade AS (
                            SELECT product_id,
                                   sum(ordered) FILTER (WHERE NOT sales) AS p_ordered,
                                   sum(fulfilled) FILTER (WHERE NOT sales AND NOT direct) AS p_received,
                                   sum(fulfilled) FILTER (WHERE NOT sales AND direct) AS p_direct,
                                   sum(remaining) FILTER (WHERE NOT sales) AS p_remaining,
                                   sum(remaining) FILTER (WHERE NOT sales AND direct) AS p_direct_remaining,
                                   sum(ordered) FILTER (WHERE sales) AS s_ordered,
                                   sum(fulfilled) FILTER (WHERE sales) AS s_delivered,
                                   sum(fulfilled) FILTER (WHERE sales AND direct) AS s_direct,
                                   sum(remaining) FILTER (WHERE sales) AS s_remaining,
                                   sum(remaining) FILTER (WHERE sales AND direct) AS s_direct_remaining
                            FROM lines
                            GROUP BY product_id),
                        allocated AS (
                            SELECT a.product_id,
                                   sum(a.quantity - a.consumed_quantity) FILTER (WHERE a.source_type = 'STOCK') AS a_stock,
                                   sum(a.quantity - a.consumed_quantity) FILTER (WHERE a.source_type = 'RECEIVED')
                                       AS a_received,
                                   sum(a.quantity - a.consumed_quantity) FILTER (WHERE a.source_type = 'PLANNED')
                                       AS a_planned
                            FROM allocation.allocations a
                            WHERE a.project_id = :id AND a.status = 'ACTIVE'
                            GROUP BY a.product_id)
                        SELECT pr.id, pr.item_code, pr.product_name, pr.serial_managed,
                               coalesce(t.p_ordered, 0) AS p_ordered, coalesce(t.p_received, 0) AS p_received,
                               coalesce(t.p_direct, 0) AS p_direct, coalesce(t.p_remaining, 0) AS p_remaining,
                               coalesce(t.p_direct_remaining, 0) AS p_direct_remaining,
                               coalesce(t.s_ordered, 0) AS s_ordered, coalesce(t.s_delivered, 0) AS s_delivered,
                               coalesce(t.s_direct, 0) AS s_direct, coalesce(t.s_remaining, 0) AS s_remaining,
                               coalesce(t.s_direct_remaining, 0) AS s_direct_remaining,
                               coalesce(a.a_stock, 0) AS a_stock, coalesce(a.a_received, 0) AS a_received,
                               coalesce(a.a_planned, 0) AS a_planned
                        FROM trade t
                        FULL JOIN allocated a ON a.product_id = t.product_id
                        JOIN product.products pr ON pr.id = coalesce(t.product_id, a.product_id)
                        ORDER BY pr.item_code, pr.id
                        """.formatted(COUNTED))
                .param("id", projectId)
                .query((rs, n) -> ProgressItem.of(
                        new ProgressProduct(
                                rs.getObject("id", UUID.class),
                                rs.getString("item_code"),
                                rs.getString("product_name"),
                                rs.getBoolean("serial_managed")),
                        new ProgressPurchase(
                                rs.getInt("p_ordered"),
                                rs.getInt("p_received"),
                                rs.getInt("p_direct"),
                                rs.getInt("p_remaining")),
                        new ProgressSales(
                                rs.getInt("s_ordered"),
                                rs.getInt("s_delivered"),
                                rs.getInt("s_direct"),
                                rs.getInt("s_remaining"),
                                rs.getInt("s_direct_remaining")),
                        new ProgressAllocation(rs.getInt("a_stock"), rs.getInt("a_received"), rs.getInt("a_planned")),
                        rs.getInt("p_direct_remaining")))
                .list();
    }
}
