package kr.co.unipoint.asset.dashboard.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.dashboard.application.HomeQueries;
import kr.co.unipoint.asset.dashboard.application.HomeView;
import kr.co.unipoint.asset.dashboard.application.HomeView.Category;
import kr.co.unipoint.asset.dashboard.application.HomeView.CategoryStock;
import kr.co.unipoint.asset.dashboard.application.HomeView.ProjectCounts;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link HomeQueries}의 JdbcClient 구현. 프로젝트·재고·제품·위치·배정 테이블을 읽기만 한다. 배정 가능 수량은 배정 화면의 "배정 가능 수량"과 같은 식(자사
 * 창고 정상 재고 − 활성 보유 배정, 제품·소유마다)이다.
 */
@Component
class JdbcHomeQueries implements HomeQueries {

    private final JdbcClient jdbc;

    JdbcHomeQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 두 집계가 같은 시점을 보도록 한 스냅숏에서 읽는다. */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HomeView home() {
        return new HomeView(projectCounts(), categories());
    }

    private ProjectCounts projectCounts() {
        return jdbc.sql("""
                        SELECT count(*) FILTER (WHERE x.purchase) AS purchase,
                               count(*) FILTER (WHERE x.sales) AS sales,
                               count(*) FILTER (WHERE x.pre_order) AS pre_order
                        FROM (SELECT bool_or(d.trade_type = 'PURCHASE') AS purchase,
                                     bool_or(d.trade_type = 'SALES') AS sales,
                                     bool_or(d.trade_type = 'PRE_ORDER') AS pre_order
                              FROM project.projects p
                              JOIN project.trade_documents d
                                ON d.project_id = p.id AND d.deleted_at IS NULL AND d.status <> 'CANCELLED'
                              WHERE p.deleted_at IS NULL AND p.status = 'ACTIVE' AND p.project_code <> 'STOCK'
                              GROUP BY p.id) x
                        """)
                .query((rs, n) ->
                        new ProjectCounts(rs.getLong("purchase"), rs.getLong("sales"), rs.getLong("pre_order")))
                .single();
    }

    private List<CategoryStock> categories() {
        return jdbc.sql("""
                        WITH stock AS (
                            SELECT pr.category_id, b.product_id, b.owner_type, b.owner_partner_id,
                                   sum(b.quantity) AS total,
                                   sum(b.quantity) FILTER (WHERE b.stock_condition = 'AVAILABLE') AS available
                            FROM inventory.stock_balances b
                            JOIN warehouse.locations l ON l.id = b.location_id AND l.location_type = 'INTERNAL'
                            JOIN product.products pr ON pr.id = b.product_id
                            GROUP BY pr.category_id, b.product_id, b.owner_type, b.owner_partner_id),
                        allocated AS (
                            SELECT a.product_id, a.owner_type, a.owner_partner_id,
                                   sum(a.quantity - a.consumed_quantity) AS quantity
                            FROM allocation.allocations a
                            WHERE a.status = 'ACTIVE' AND a.source_type = 'STOCK'
                            GROUP BY a.product_id, a.owner_type, a.owner_partner_id)
                        SELECT c.id, c.code, c.name, c.sort_order,
                               coalesce(sum(s.total), 0) AS warehouse_qty,
                               coalesce(sum(greatest(coalesce(s.available, 0) - coalesce(a.quantity, 0), 0)), 0)
                                   AS available_qty
                        FROM product.product_categories c
                        LEFT JOIN stock s ON s.category_id = c.id
                        LEFT JOIN allocated a
                          ON a.product_id = s.product_id AND a.owner_type = s.owner_type
                         AND a.owner_partner_id IS NOT DISTINCT FROM s.owner_partner_id
                        WHERE c.deleted_at IS NULL
                        GROUP BY c.id, c.code, c.name, c.sort_order, c.is_active
                        HAVING c.is_active OR coalesce(sum(s.total), 0) > 0
                        ORDER BY c.sort_order, c.code
                        """)
                .query((rs, n) -> new CategoryStock(
                        new Category(
                                rs.getObject("id", UUID.class),
                                rs.getString("code"),
                                rs.getString("name"),
                                rs.getInt("sort_order")),
                        rs.getLong("warehouse_qty"),
                        rs.getLong("available_qty")))
                .list();
    }
}
