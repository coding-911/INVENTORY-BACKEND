package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import kr.co.unipoint.asset.cost.application.StockValuationFilter;
import kr.co.unipoint.asset.cost.application.StockValuationQueries;
import kr.co.unipoint.asset.cost.application.StockValuationView.ProductRef;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook.Movement;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@link StockValuationQueries}의 JdbcClient 구현. 원장·거래 문서·납품·대차 정산은 아래 모듈 테이블을 읽는다(조회 JOIN, directory-structure 5절).
 * 이동평균은 순서대로 쌓아야 해 SQL 집계로 낼 수 없으므로 원장 행을 한 줄씩 읽어(행을 모아 두지 않고) 장부에 넘긴다.
 */
@Repository
class JdbcStockValuationQueries implements StockValuationQueries {

    /** 확정된 자사 소유 행. 취소된 행과 취소 행은 처리가 없던 것으로 뺀다(취소가 기준일 뒤여도). */
    private static final String OWN_ENTRY = """
            t.status = 'POSTED' AND e.owner_type = 'OWN' AND e.business_date <= :asOf
            AND t.transaction_type <> 'REVERSAL' AND e.reversal_of_entry_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
            """;

    /**
     * 수량 품목의 차입 상환 행은 거래 품목 자리에 대차 품목을 넣는다(차입 장비 원가, 13.2 ① 현물 상환). 정산 원장 줄은 대차 품목을 가리키지 않으므로 같은 처리의 정산 기록에서 찾는다(제품·수량이 같은 것이 여럿이면 순서대로 짝짓는다). 들어오는 행의 단가: 발주 입고는 발주 품목 단가, 초기 재고·발주 없이 입고는 그 원장 행에 넣은 단가, 매입 전환은 그 처리의 전환 매입 문서에서 같은 제품 품목 단가(수량 가중 평균),
     * 고객 반품·교체 회수는 직납 발주 단가(장비는 그 장비의 직납, 수량은 그 매출 품목의 직납).
     */
    private static final String REPLAY = """
            SELECT e.transaction_id, t.transaction_type, e.product_id, e.location_id, e.stock_condition, e.quantity_delta,
                   e.equipment_id,
                   CASE WHEN t.transaction_type = 'LOAN_IN_REPAY' THEN rp.loan_line_id ELSE e.trade_line_id END AS line_id,
                   CASE t.transaction_type
                       WHEN 'RECEIPT' THEN lp.unit_price_krw
                       WHEN 'OPENING' THEN oc.unit_cost_krw
                       WHEN 'UNPLANNED_RECEIPT' THEN oc.unit_cost_krw
                       WHEN 'OWNERSHIP_TRANSFER' THEN cv.unit_price_krw
                       ELSE coalesce(de.unit_price_krw, ds.unit_price_krw)
                   END AS price
            FROM inventory.ledger_entries e
            JOIN inventory.stock_transactions t ON t.id = e.transaction_id
            LEFT JOIN cost.line_prices lp ON t.transaction_type = 'RECEIPT' AND lp.trade_line_id = e.trade_line_id
            LEFT JOIN cost.opening_costs oc
              ON t.transaction_type IN ('OPENING', 'UNPLANNED_RECEIPT') AND oc.ledger_entry_id = e.id
            LEFT JOIN LATERAL (
                SELECT sum(p.unit_price_krw * l.quantity) / nullif(sum(l.quantity), 0) AS unit_price_krw
                FROM project.trade_lines l
                JOIN cost.line_prices p ON p.trade_line_id = l.id
                WHERE t.transaction_type = 'OWNERSHIP_TRANSFER' AND e.quantity_delta > 0
                  AND l.product_id = e.product_id AND l.deleted_at IS NULL
                  AND l.document_id IN (SELECT s.trade_document_id FROM loan.loan_settlements s
                                        WHERE s.transaction_id = t.id AND s.method = 'CONVERT')
            ) cv ON true
            LEFT JOIN LATERAL (
                SELECT p.unit_price_krw
                FROM delivery.delivery_lines dl
                JOIN cost.line_prices p ON p.trade_line_id = dl.purchase_line_id
                WHERE t.transaction_type IN ('CUSTOMER_RETURN', 'EXCHANGE') AND e.quantity_delta > 0
                  AND e.equipment_id IS NOT NULL AND dl.equipment_id = e.equipment_id
                ORDER BY dl.id DESC
                LIMIT 1
            ) de ON true
            LEFT JOIN LATERAL (
                SELECT sum(p.unit_price_krw * dl.quantity) / nullif(sum(dl.quantity), 0) AS unit_price_krw
                FROM delivery.delivery_lines dl
                JOIN cost.line_prices p ON p.trade_line_id = dl.purchase_line_id
                WHERE t.transaction_type = 'CUSTOMER_RETURN' AND e.quantity_delta > 0
                  AND e.equipment_id IS NULL AND dl.sales_line_id = e.trade_line_id
            ) ds ON true
            LEFT JOIN LATERAL (
                SELECT n.loan_line_id
                FROM (SELECT s.loan_line_id, row_number() OVER (ORDER BY s.id) AS seq
                      FROM loan.loan_settlements s
                      WHERE t.transaction_type = 'LOAN_IN_REPAY' AND e.equipment_id IS NULL
                        AND s.transaction_id = t.id AND s.method = 'IN_KIND' AND s.status = 'POSTED'
                        AND s.settled_product_id = e.product_id AND s.quantity = -e.quantity_delta) n
                WHERE n.seq = (SELECT count(*) FROM inventory.ledger_entries x
                               WHERE x.transaction_id = t.id AND x.product_id = e.product_id
                                 AND x.quantity_delta = e.quantity_delta AND x.line_no <= e.line_no)
            ) rp ON true
            WHERE
            """ + OWN_ENTRY + """
            ORDER BY e.business_date, t.posted_at, t.id, e.line_no
            """;

    private final JdbcClient jdbc;

    JdbcStockValuationQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replay(LocalDate asOfDate, Consumer<List<Movement>> transactions) {
        List<Movement> current = new ArrayList<>();
        UUID[] currentId = {null};
        jdbc.sql(REPLAY).param("asOf", asOfDate).query((RowCallbackHandler) rs -> {
            UUID transactionId = rs.getObject("transaction_id", UUID.class);
            if (!transactionId.equals(currentId[0]) && !current.isEmpty()) {
                transactions.accept(List.copyOf(current));
                current.clear();
            }
            currentId[0] = transactionId;
            current.add(new Movement(
                    rs.getString("transaction_type"),
                    rs.getObject("product_id", UUID.class),
                    rs.getObject("location_id", UUID.class),
                    rs.getString("stock_condition"),
                    rs.getInt("quantity_delta"),
                    rs.getObject("equipment_id", UUID.class),
                    rs.getObject("line_id", UUID.class),
                    rs.getBigDecimal("price")));
        });
        if (!current.isEmpty()) {
            transactions.accept(List.copyOf(current));
        }
    }

    @Override
    public List<LocationHolding> locationHoldings(LocalDate asOfDate) {
        return jdbc.sql("""
                        SELECT e.product_id, e.location_id, sum(e.quantity_delta) AS quantity
                        FROM inventory.ledger_entries e
                        JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                        WHERE
                        """ + OWN_ENTRY + """
                        GROUP BY e.product_id, e.location_id
                        HAVING sum(e.quantity_delta) <> 0
                        """)
                .param("asOf", asOfDate)
                .query((rs, n) -> new LocationHolding(
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("location_id", UUID.class),
                        rs.getInt("quantity")))
                .list();
    }

    @Override
    public Optional<Integer> closedValuationVersion(YearMonth period) {
        return jdbc.sql("""
                        SELECT c.snapshot_version
                        FROM inventory.period_closings c
                        WHERE c.period = :period AND c.status = 'CLOSED'
                          AND EXISTS (SELECT 1 FROM cost.closing_valuations v
                                      WHERE v.period = c.period AND v.snapshot_version = c.snapshot_version)
                        """)
                .param("period", period.toString())
                .query(Integer.class)
                .optional();
    }

    @Override
    public List<ClosedHolding> closedHoldings(YearMonth period, int snapshotVersion, StockValuationFilter filter) {
        Conditions conditions = conditions(filter);
        String sql = """
                SELECT p.id, p.item_code, p.product_name, p.unit, c.name AS category_name, sum(v.quantity) AS quantity,
                       sum(v.unknown_quantity) AS unknown_quantity, max(v.moving_average_krw) AS moving_average_krw
                FROM cost.closing_valuations v
                JOIN warehouse.locations loc ON loc.id = v.location_id
                JOIN product.products p ON p.id = v.product_id
                JOIN product.product_categories c ON c.id = p.category_id
                WHERE v.period = :period AND v.snapshot_version = :version
                """ + and(conditions.place()) + and(conditions.product()) + """
                GROUP BY p.id, c.name
                HAVING sum(v.quantity) > 0
                ORDER BY p.item_code, p.id
                """;
        return jdbc.sql(sql)
                .params(conditions.params())
                .param("period", period.toString())
                .param("version", snapshotVersion)
                .query((rs, n) -> new ClosedHolding(
                        new ProductRef(
                                rs.getObject("id", UUID.class),
                                rs.getString("item_code"),
                                rs.getString("product_name"),
                                rs.getString("unit"),
                                rs.getString("category_name")),
                        rs.getInt("quantity"),
                        rs.getInt("unknown_quantity"),
                        rs.getObject("moving_average_krw", BigDecimal.class)))
                .list();
    }

    /** 위치 조건(창고)과 제품 조건(제품·품목군·글자). 지금 계산과 마감 때 저장한 값이 같은 조건을 쓴다. */
    private record Conditions(List<String> place, List<String> product, Map<String, Object> params) {}

    private static Conditions conditions(StockValuationFilter filter) {
        List<String> place = new ArrayList<>();
        List<String> product = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.warehouseId() != null) {
            place.add("loc.location_type = 'INTERNAL' AND loc.warehouse_id = :warehouseId");
            params.put("warehouseId", filter.warehouseId());
        }
        if (filter.productId() != null) {
            product.add("p.id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.categoryId() != null) {
            product.add("p.category_id = :categoryId");
            params.put("categoryId", filter.categoryId());
        }
        if (filter.keyword() != null && !filter.keyword().isBlank()) {
            product.add("(p.item_code ILIKE :keyword ESCAPE '\\' OR p.product_name ILIKE :keyword ESCAPE '\\')");
            params.put("keyword", "%" + escapeLike(filter.keyword().strip()) + "%");
        }
        return new Conditions(place, product, params);
    }

    @Override
    public List<Holding> holdings(StockValuationFilter filter) {
        Conditions conditions = conditions(filter);
        List<String> place = conditions.place();
        List<String> product = conditions.product();
        Map<String, Object> params = conditions.params();
        params.put("asOf", filter.asOfDate());
        String sql = """
                WITH own AS (
                    SELECT e.product_id, e.location_id, sum(e.quantity_delta) AS quantity
                    FROM inventory.ledger_entries e
                    JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                    JOIN warehouse.locations loc ON loc.id = e.location_id
                    WHERE
                """ + OWN_ENTRY + and(place) + """
                    GROUP BY e.product_id, e.location_id
                )
                SELECT p.id, p.item_code, p.product_name, p.unit, c.name AS category_name, sum(own.quantity) AS quantity,
                       array_agg(own.location_id) FILTER (WHERE own.quantity > 0) AS location_ids
                FROM own
                JOIN product.products p ON p.id = own.product_id
                JOIN product.product_categories c ON c.id = p.category_id
                WHERE true
                """ + and(product) + """
                GROUP BY p.id, c.name
                HAVING sum(own.quantity) > 0
                ORDER BY p.item_code, p.id
                """;
        return jdbc.sql(sql).params(params).query((rs, n) -> holding(rs)).list();
    }

    private static Holding holding(ResultSet rs) throws SQLException {
        Array locations = rs.getArray("location_ids");
        List<UUID> locationIds = locations == null ? List.of() : Arrays.asList((UUID[]) locations.getArray());
        return new Holding(
                new ProductRef(
                        rs.getObject("id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("product_name"),
                        rs.getString("unit"),
                        rs.getString("category_name")),
                rs.getInt("quantity"),
                locationIds);
    }

    private static String and(List<String> conditions) {
        return conditions.stream().map(c -> " AND " + c + "\n").reduce("", String::concat);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
