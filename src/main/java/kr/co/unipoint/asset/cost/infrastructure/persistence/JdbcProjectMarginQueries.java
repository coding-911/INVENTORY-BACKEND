package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Product;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link ProjectMarginQueries}의 JdbcClient 구현. 거래 문서·배정·원장·납품·대차는 아래 모듈 테이블을 읽는다(조회 JOIN, directory-structure 5절). */
@Repository
class JdbcProjectMarginQueries implements ProjectMarginQueries {

    /** 확정된 원장 행. 취소된 행과 취소 행은 처리가 없던 것으로 뺀다. */
    private static final String VALID_ENTRY = """
            t.status = 'POSTED' AND t.transaction_type <> 'REVERSAL' AND e.reversal_of_entry_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
            """;

    /** 프로젝트의 취소·삭제되지 않은 문서에서 빼지 않은 품목. */
    private static final String PROJECT_LINE = """
            d.project_id = :projectId AND d.deleted_at IS NULL AND d.status <> 'CANCELLED' AND l.deleted_at IS NULL
            """;

    /** 배정 출처 단계. 전환은 앞 단계 → 뒤 단계로만 간다. */
    private static final String STAGE_A = "CASE a.source_type WHEN 'PLANNED' THEN 0 WHEN 'RECEIVED' THEN 1 ELSE 2 END";

    private static final String STAGE_R = "CASE n.source_type WHEN 'PLANNED' THEN 0 WHEN 'RECEIVED' THEN 1 ELSE 2 END";

    private final JdbcClient jdbc;

    JdbcProjectMarginQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean exists(UUID projectId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM project.projects WHERE id = :id AND deleted_at IS NULL)")
                .param("id", projectId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<TradeLine> tradeLines(UUID projectId) {
        return jdbc.sql("""
                        SELECT l.id, l.document_id, d.document_no, d.trade_type, l.line_no, l.product_id, l.quantity,
                               l.opening_fulfilled_quantity, l.fulfilled_quantity, l.closed_quantity, l.route,
                               p.unit_price_krw
                        FROM project.trade_lines l
                        JOIN project.trade_documents d ON d.id = l.document_id
                        LEFT JOIN cost.line_prices p ON p.trade_line_id = l.id
                        WHERE
                        """ + PROJECT_LINE + """
                        ORDER BY d.document_date, d.id, l.line_no
                        """)
                .param("projectId", projectId)
                .query((rs, n) -> new TradeLine(
                        rs.getObject("id", UUID.class),
                        rs.getObject("document_id", UUID.class),
                        rs.getString("document_no"),
                        rs.getString("trade_type"),
                        rs.getInt("line_no"),
                        rs.getObject("product_id", UUID.class),
                        rs.getInt("quantity"),
                        rs.getInt("opening_fulfilled_quantity"),
                        rs.getInt("fulfilled_quantity"),
                        rs.getInt("closed_quantity"),
                        rs.getString("route"),
                        rs.getBigDecimal("unit_price_krw")))
                .list();
    }

    /** 전환해 나간 수량: 이 배정이 앞 단계인 전환 이력의 합(전환 취소는 음수로 남는다). */
    @Override
    public List<AllocatedRow> allocations(UUID projectId) {
        return jdbc.sql("""
                        SELECT a.product_id, a.equipment_id, a.owner_type, a.source_trade_line_id, p.unit_price_krw,
                               (CASE WHEN a.status = 'RELEASED' THEN a.consumed_quantity ELSE a.quantity END)
                               - coalesce((SELECT sum(ev.quantity)
                                           FROM allocation.allocation_events ev
                                           JOIN allocation.allocations n ON n.id = ev.related_allocation_id
                                           WHERE ev.allocation_id = a.id AND ev.action = 'CONVERT'
                                             AND\s""" + STAGE_A + " < " + STAGE_R + """
                                          ), 0) AS quantity
                        FROM allocation.allocations a
                        LEFT JOIN cost.line_prices p ON p.trade_line_id = a.source_trade_line_id
                        WHERE a.target_type = 'PROJECT' AND a.project_id = :projectId
                        """)
                .param("projectId", projectId)
                .query((rs, n) -> new AllocatedRow(
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("equipment_id", UUID.class),
                        rs.getString("owner_type"),
                        rs.getObject("source_trade_line_id", UUID.class),
                        rs.getBigDecimal("unit_price_krw"),
                        rs.getInt("quantity")))
                .list();
    }

    @Override
    public List<IssueRow> warehouseIssues(UUID projectId) {
        return jdbc.sql("""
                        SELECT e.trade_line_id, e.product_id, e.owner_type, e.equipment_id, -e.quantity_delta AS quantity
                        FROM project.trade_documents d
                        JOIN project.trade_lines l ON l.document_id = d.id
                        JOIN inventory.ledger_entries e ON e.trade_line_id = l.id
                        JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                        WHERE d.project_id = :projectId AND d.trade_type = 'SALES' AND l.route = 'WAREHOUSE'
                          AND t.transaction_type IN ('ISSUE', 'CUSTOMER_RETURN') AND
                        """ + VALID_ENTRY + """
                        ORDER BY e.business_date, t.posted_at, e.line_no
                        """)
                .param("projectId", projectId)
                .query((rs, n) -> new IssueRow(
                        rs.getObject("trade_line_id", UUID.class),
                        rs.getObject("product_id", UUID.class),
                        rs.getString("owner_type"),
                        rs.getObject("equipment_id", UUID.class),
                        rs.getInt("quantity")))
                .list();
    }

    @Override
    public List<DirectRow> directDeliveries(UUID projectId) {
        return jdbc.sql("""
                        SELECT dl.sales_line_id, dl.product_id, dl.equipment_id, dl.quantity - dl.returned_quantity AS quantity,
                               dl.purchase_line_id, p.unit_price_krw, dl.loan_line_id
                        FROM delivery.deliveries d
                        JOIN delivery.delivery_lines dl ON dl.delivery_id = d.id
                        LEFT JOIN cost.line_prices p ON p.trade_line_id = dl.purchase_line_id
                        WHERE d.project_id = :projectId AND d.route = 'DIRECT' AND d.status = 'POSTED'
                          AND dl.quantity > dl.returned_quantity
                        ORDER BY d.delivery_date, d.id, dl.line_no
                        """)
                .param("projectId", projectId)
                .query((rs, n) -> new DirectRow(
                        rs.getObject("sales_line_id", UUID.class),
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("equipment_id", UUID.class),
                        rs.getInt("quantity"),
                        rs.getObject("purchase_line_id", UUID.class),
                        rs.getBigDecimal("unit_price_krw"),
                        rs.getObject("loan_line_id", UUID.class)))
                .list();
    }

    @Override
    public List<ExchangeRow> exchanges(UUID projectId) {
        return jdbc.sql("""
                        SELECT i.product_id, i.equipment_id AS returned_id, o.equipment_id AS replacement_id
                        FROM inventory.stock_transactions t
                        JOIN inventory.ledger_entries i ON i.transaction_id = t.id AND i.quantity_delta > 0
                        JOIN inventory.ledger_entries o ON o.transaction_id = t.id AND o.quantity_delta < 0
                             AND o.pair_id = i.pair_id
                        WHERE t.transaction_type = 'EXCHANGE' AND t.status = 'POSTED'
                          AND t.source_type = 'PROJECT' AND t.source_id = :projectId
                          AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r
                                          WHERE r.reversal_of_entry_id IN (i.id, o.id))
                        ORDER BY t.business_date, t.posted_at, i.line_no
                        """)
                .param("projectId", projectId)
                .query((rs, n) -> new ExchangeRow(
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("returned_id", UUID.class),
                        rs.getObject("replacement_id", UUID.class)))
                .list();
    }

    /**
     * 값이 매겨져 들어온 자사 행은 마지막 것(업무 날짜 → 확정 순). 단가는 이동평균 장부와 같은 곳에서 읽는다: 발주 입고 = 발주 품목, 초기 재고·발주 없이 입고 = 그 원장 행에 넣은 단가,
     * 매입 전환 = 전환 매입 문서의 같은 제품 품목(수량 가중 평균). 빌려 온 대차 품목은 그 장비를 받은 원장 행(차입 입고·임시 설치)이나 차입 직납 회차에서 찾는다.
     */
    @Override
    public Map<UUID, EquipmentCost> equipmentCosts(Collection<UUID> equipmentIds) {
        Map<UUID, EquipmentCost> costs = new HashMap<>();
        jdbc.sql("""
                        SELECT ids.id, priced.transaction_type, priced.price, direct.found AS direct_found,
                               direct.price AS direct_price, loan.loan_line_id
                        FROM unnest(CAST(:ids AS uuid[])) AS ids(id)
                        LEFT JOIN LATERAL (
                            SELECT t.transaction_type,
                                   CASE t.transaction_type
                                       WHEN 'RECEIPT' THEN lp.unit_price_krw
                                       WHEN 'OPENING' THEN oc.unit_cost_krw
                                       WHEN 'UNPLANNED_RECEIPT' THEN oc.unit_cost_krw
                                       ELSE cv.unit_price_krw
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
                                WHERE t.transaction_type = 'OWNERSHIP_TRANSFER'
                                  AND l.product_id = e.product_id AND l.deleted_at IS NULL
                                  AND l.document_id IN (SELECT s.trade_document_id FROM loan.loan_settlements s
                                                        WHERE s.transaction_id = t.id AND s.method = 'CONVERT')
                            ) cv ON true
                            WHERE e.equipment_id = ids.id AND e.owner_type = 'OWN' AND e.quantity_delta > 0
                              AND t.transaction_type IN ('RECEIPT', 'OPENING', 'UNPLANNED_RECEIPT', 'OWNERSHIP_TRANSFER') AND
                        """ + VALID_ENTRY + """
                            ORDER BY e.business_date DESC, t.posted_at DESC
                            LIMIT 1
                        ) priced ON true
                        LEFT JOIN LATERAL (
                            SELECT true AS found, p.unit_price_krw AS price
                            FROM delivery.delivery_lines dl
                            JOIN delivery.deliveries d ON d.id = dl.delivery_id
                            LEFT JOIN cost.line_prices p ON p.trade_line_id = dl.purchase_line_id
                            WHERE dl.equipment_id = ids.id AND dl.purchase_line_id IS NOT NULL AND d.status = 'POSTED'
                            ORDER BY d.delivery_date DESC, dl.id DESC
                            LIMIT 1
                        ) direct ON true
                        LEFT JOIN LATERAL (
                            SELECT x.loan_line_id
                            FROM (
                                SELECT e.loan_line_id, e.business_date AS at
                                FROM inventory.ledger_entries e
                                JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                                WHERE e.equipment_id = ids.id AND e.owner_type = 'THIRD_PARTY' AND e.quantity_delta > 0
                                  AND e.loan_line_id IS NOT NULL AND
                        """ + VALID_ENTRY + """
                                UNION ALL
                                SELECT dl.loan_line_id, d.delivery_date
                                FROM delivery.delivery_lines dl
                                JOIN delivery.deliveries d ON d.id = dl.delivery_id
                                WHERE dl.equipment_id = ids.id AND dl.loan_line_id IS NOT NULL AND d.status = 'POSTED'
                            ) x
                            ORDER BY x.at DESC
                            LIMIT 1
                        ) loan ON true
                        """)
                .param("ids", equipmentIds.toArray(UUID[]::new))
                .query((RowCallbackHandler) rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    String type = rs.getString("transaction_type");
                    if (type != null) {
                        costs.put(id, new EquipmentCost(basis(type), rs.getBigDecimal("price"), null));
                    } else if (rs.getObject("direct_found") != null) {
                        costs.put(id, new EquipmentCost("DIRECT", rs.getBigDecimal("direct_price"), null));
                    } else {
                        costs.put(id, new EquipmentCost(null, null, rs.getObject("loan_line_id", UUID.class)));
                    }
                });
        return costs;
    }

    private static String basis(String transactionType) {
        return switch (transactionType) {
            case "RECEIPT" -> "SERIAL_RECEIPT";
            case "OPENING" -> "OPENING";
            case "UNPLANNED_RECEIPT" -> "UNPLANNED_RECEIPT";
            default -> "LOAN_CONVERT";
        };
    }

    @Override
    public List<SettlementRow> settlements(Collection<UUID> loanLineIds) {
        return jdbc.sql("""
                        SELECT s.loan_line_id, s.method, s.quantity, s.equipment_id,
                               (SELECT sum(p.unit_price_krw * l.quantity) / nullif(sum(l.quantity), 0)
                                FROM project.trade_lines l
                                JOIN cost.line_prices p ON p.trade_line_id = l.id
                                WHERE s.method = 'CONVERT' AND l.document_id = s.trade_document_id
                                  AND l.product_id = coalesce(s.settled_product_id, ll.product_id)
                                  AND l.deleted_at IS NULL) AS convert_price
                        FROM loan.loan_settlements s
                        JOIN loan.loan_lines ll ON ll.id = s.loan_line_id
                        WHERE s.loan_line_id IN (:ids) AND s.status = 'POSTED' AND s.method IN ('IN_KIND', 'CONVERT')
                        """)
                .param("ids", loanLineIds)
                .query((rs, n) -> new SettlementRow(
                        rs.getObject("loan_line_id", UUID.class),
                        rs.getString("method"),
                        rs.getInt("quantity"),
                        rs.getObject("equipment_id", UUID.class),
                        rs.getBigDecimal("convert_price")))
                .list();
    }

    @Override
    public BigDecimal extraCosts(UUID projectId) {
        return jdbc.sql("""
                        SELECT coalesce(sum(amount_krw), 0) FROM cost.extra_costs
                        WHERE project_id = :projectId AND deleted_at IS NULL
                        """)
                .param("projectId", projectId)
                .query(BigDecimal.class)
                .single();
    }

    @Override
    public Map<UUID, Product> products(Collection<UUID> productIds) {
        Map<UUID, Product> products = new HashMap<>();
        jdbc.sql("SELECT id, item_code, product_name FROM product.products WHERE id IN (:ids)")
                .param("ids", productIds)
                .query((RowCallbackHandler) rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    products.put(id, new Product(id, rs.getString("item_code"), rs.getString("product_name")));
                });
        return products;
    }
}
