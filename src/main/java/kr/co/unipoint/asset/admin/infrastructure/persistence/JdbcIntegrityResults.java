package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.util.EnumMap;
import java.util.Map;
import kr.co.unipoint.asset.admin.domain.IntegrityCheck;
import kr.co.unipoint.asset.admin.domain.IntegrityResults;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link IntegrityResults} 구현. 점검 SQL은 불변 조건 10절의 쿼리이고 여러 스키마를 읽기만 한다(docs/dev/directory-structure.md 5절 admin). 각 SQL은
 * {@code target_type}, {@code target_key}와 그 밖의 칸(→ {@code detail} JSON)을 낸다. 열린 결과는 {@code ux_integrity_check_results_open}으로
 * 찾는다.
 */
@Component
class JdbcIntegrityResults implements IntegrityResults {

    /** 점검 권고 잠금의 첫 키. */
    private static final int LOCK_CLASS = 7302;

    private static final String STOCK_KEY =
            "concat_ws('|', %1$s.product_id, %1$s.location_id, %1$s.stock_condition, %1$s.owner_type,"
                    + " coalesce(%1$s.owner_partner_id::text, ''))";

    private static final Map<IntegrityCheck, String> SQL = new EnumMap<>(IntegrityCheck.class);

    static {
        SQL.put(IntegrityCheck.C1, """
                WITH l AS (
                    SELECT product_id, location_id, stock_condition, owner_type, owner_partner_id, sum(quantity_delta) AS qty
                    FROM inventory.ledger_entries
                    GROUP BY product_id, location_id, stock_condition, owner_type, owner_partner_id
                ), k AS (
                    SELECT coalesce(b.product_id, l.product_id) AS product_id,
                           coalesce(b.location_id, l.location_id) AS location_id,
                           coalesce(b.stock_condition, l.stock_condition) AS stock_condition,
                           coalesce(b.owner_type, l.owner_type) AS owner_type,
                           coalesce(b.owner_partner_id, l.owner_partner_id) AS owner_partner_id,
                           coalesce(b.quantity, 0) AS balance_qty, coalesce(l.qty, 0) AS ledger_qty
                    FROM inventory.stock_balances b
                    FULL JOIN l ON l.product_id = b.product_id AND l.location_id = b.location_id
                                AND l.stock_condition = b.stock_condition AND l.owner_type = b.owner_type
                                AND l.owner_partner_id IS NOT DISTINCT FROM b.owner_partner_id
                )
                SELECT 'STOCK_KEY' AS target_type, %s AS target_key,
                       k.product_id AS "productId", k.location_id AS "locationId", k.stock_condition AS "stockCondition",
                       k.owner_type AS "ownerType", k.owner_partner_id AS "ownerPartnerId",
                       k.balance_qty AS "balanceQuantity", k.ledger_qty AS "ledgerQuantity"
                FROM k
                WHERE k.balance_qty <> k.ledger_qty
                """.formatted(STOCK_KEY.formatted("k")));
        SQL.put(IntegrityCheck.C2, """
                SELECT 'EQUIPMENT' AS target_type, equipment_id::text AS target_key, sum(quantity_delta) AS "quantity"
                FROM inventory.ledger_entries
                WHERE equipment_id IS NOT NULL
                GROUP BY equipment_id
                HAVING sum(quantity_delta) NOT IN (0, 1)
                """);
        SQL.put(IntegrityCheck.C3, """
                SELECT 'EQUIPMENT' AS target_type, equipment_id::text AS target_key, count(*) AS "places"
                FROM (SELECT equipment_id, location_id, stock_condition, owner_type, owner_partner_id
                      FROM inventory.ledger_entries WHERE equipment_id IS NOT NULL
                      GROUP BY 1, 2, 3, 4, 5 HAVING sum(quantity_delta) <> 0) t
                GROUP BY equipment_id HAVING count(*) > 1
                """);
        SQL.put(IntegrityCheck.C4, """
                SELECT 'LEDGER_PAIR' AS target_type, pair_id::text AS target_key, sum(quantity_delta) AS "quantity",
                       (array_agg(transaction_id))[1] AS "transactionId"
                FROM inventory.ledger_entries
                WHERE pair_id IS NOT NULL
                GROUP BY pair_id HAVING sum(quantity_delta) <> 0
                """);
        SQL.put(IntegrityCheck.C5, """
                SELECT 'PRODUCT' AS target_type, a.product_id::text AS target_key,
                       sum(a.quantity - a.consumed_quantity) AS "allocated", coalesce(s.qty, 0) AS "available"
                FROM allocation.allocations a
                LEFT JOIN (SELECT b.product_id, sum(b.quantity) AS qty
                           FROM inventory.stock_balances b JOIN warehouse.locations loc ON loc.id = b.location_id
                           WHERE b.stock_condition = 'AVAILABLE' AND loc.location_type = 'INTERNAL'
                           GROUP BY b.product_id) s ON s.product_id = a.product_id
                WHERE a.status = 'ACTIVE' AND a.source_type = 'STOCK'
                GROUP BY a.product_id, s.qty
                HAVING sum(a.quantity - a.consumed_quantity) > coalesce(s.qty, 0)
                """);
        SQL.put(IntegrityCheck.C6, """
                SELECT 'STOCK_TRANSACTION' AS target_type, t.id::text AS target_key,
                       t.transaction_no AS "transactionNo", t.business_date AS "businessDate", c.cutover_date AS "cutoverDate"
                FROM inventory.stock_transactions t
                CROSS JOIN inventory.cutover c
                WHERE t.transaction_type = 'OPENING' AND t.status = 'POSTED'
                  AND t.business_date IS DISTINCT FROM c.cutover_date
                """);
        SQL.put(IntegrityCheck.C7, """
                SELECT 'EQUIPMENT' AS target_type, e.id::text AS target_key, ev.business_date AS "deliveredOn"
                FROM equipment.equipment e
                JOIN equipment.equipment_events ev ON ev.equipment_id = e.id AND ev.event_type = 'PRE_CUTOVER_DELIVERY'
                WHERE e.origin_type = 'PRE_CUTOVER_DELIVERY'
                  AND ev.business_date > (SELECT min(business_date) FROM inventory.stock_transactions
                                          WHERE transaction_type = 'OPENING' AND status = 'POSTED')
                """);
        SQL.put(IntegrityCheck.C8, """
                SELECT 'EXTRA_COST' AS target_type, c.id::text AS target_key
                FROM cost.extra_costs c
                LEFT JOIN loan.loan_documents d ON d.id = c.loan_document_id
                WHERE c.cost_type = 'RENTAL' AND (d.id IS NULL OR d.direction <> 'IN')
                UNION ALL
                SELECT 'LOAN_DOCUMENT', f.loan_document_id::text
                FROM cost.loan_fees f
                JOIN loan.loan_documents d ON d.id = f.loan_document_id
                WHERE d.direction <> 'OUT'
                """);
        SQL.put(IntegrityCheck.C9, """
                WITH lt AS (
                    SELECT e.trade_line_id AS line_id, e.quantity_delta,
                           CASE WHEN t.transaction_type = 'REVERSAL' THEN o.transaction_type
                                ELSE t.transaction_type END AS eff_type
                    FROM inventory.ledger_entries e
                    JOIN inventory.stock_transactions t ON t.id = e.transaction_id AND t.status = 'POSTED'
                    LEFT JOIN inventory.stock_transactions o ON o.id = t.related_transaction_id
                    WHERE e.trade_line_id IS NOT NULL
                ), conv AS (
                    SELECT converted_trade_document_id AS doc_id, id AS loan_id
                    FROM loan.loan_documents WHERE converted_trade_document_id IS NOT NULL
                ), expected AS (
                    SELECT l.id AS line_id,
                           CASE WHEN d.trade_type IN ('PURCHASE', 'PRE_ORDER') THEN
                                coalesce((SELECT sum(lt.quantity_delta) FROM lt
                                          WHERE lt.line_id = l.id
                                            AND lt.eff_type IN ('RECEIPT', 'SUPPLIER_RETURN', 'ADJUSTMENT')), 0)
                              + coalesce((SELECT sum(dl.quantity) FROM delivery.delivery_lines dl
                                          JOIN delivery.deliveries dv ON dv.id = dl.delivery_id AND dv.status = 'POSTED'
                                          WHERE dl.purchase_line_id = l.id), 0)
                           ELSE
                                coalesce((SELECT sum(dl.quantity - dl.returned_quantity) FROM delivery.delivery_lines dl
                                          JOIN delivery.deliveries dv ON dv.id = dl.delivery_id AND dv.status = 'POSTED'
                                          WHERE dl.sales_line_id = l.id), 0)
                           END AS qty
                    FROM project.trade_lines l
                    JOIN project.trade_documents d ON d.id = l.document_id
                    WHERE d.id NOT IN (SELECT doc_id FROM conv)
                )
                SELECT 'TRADE_LINE' AS target_type, l.id::text AS target_key,
                       l.product_id AS "productId", l.fulfilled_quantity AS "stored", x.qty AS "expected"
                FROM project.trade_lines l JOIN expected x ON x.line_id = l.id
                WHERE l.fulfilled_quantity <> x.qty
                UNION ALL
                SELECT 'TRADE_DOCUMENT', concat_ws('|', c.doc_id, s.product_id), s.product_id, s.stored, coalesce(g.qty, 0)
                FROM conv c
                JOIN (SELECT document_id, product_id, sum(fulfilled_quantity) AS stored
                      FROM project.trade_lines GROUP BY document_id, product_id) s ON s.document_id = c.doc_id
                LEFT JOIN (SELECT ll.loan_id, st.settled_product_id AS product_id, sum(st.quantity) AS qty
                           FROM loan.loan_settlements st JOIN loan.loan_lines ll ON ll.id = st.loan_line_id
                           WHERE st.method = 'CONVERT' AND st.status = 'POSTED'
                           GROUP BY 1, 2) g ON g.loan_id = c.loan_id AND g.product_id = s.product_id
                WHERE s.stored <> coalesce(g.qty, 0)
                """);
        // 소진 이력 = 출고 소진(CONSUME) + 전환 전 쪽의 전환(CONVERT, 예정 → 검수 대기 → 보유 순서로 앞쪽)
        SQL.put(IntegrityCheck.C10, """
                WITH ev AS (
                    SELECT e.allocation_id, e.quantity
                    FROM allocation.allocation_events e
                    WHERE e.action = 'CONSUME'
                    UNION ALL
                    SELECT e.allocation_id, e.quantity
                    FROM allocation.allocation_events e
                    JOIN allocation.allocations s ON s.id = e.allocation_id
                    JOIN allocation.allocations r ON r.id = e.related_allocation_id
                    WHERE e.action = 'CONVERT'
                      AND array_position(ARRAY['PLANNED', 'RECEIVED', 'STOCK']::varchar[], s.source_type)
                          < array_position(ARRAY['PLANNED', 'RECEIVED', 'STOCK']::varchar[], r.source_type)
                )
                SELECT 'ALLOCATION' AS target_type, a.id::text AS target_key, a.status AS "status", a.quantity AS "quantity",
                       a.consumed_quantity AS "consumedQuantity", coalesce(sum(ev.quantity), 0) AS "consumedByEvents"
                FROM allocation.allocations a
                LEFT JOIN ev ON ev.allocation_id = a.id
                GROUP BY a.id, a.status, a.quantity, a.consumed_quantity
                HAVING a.consumed_quantity <> coalesce(sum(ev.quantity), 0)
                    OR (a.status = 'CONSUMED' AND a.consumed_quantity <> a.quantity)
                    OR (a.status = 'ACTIVE' AND a.consumed_quantity >= a.quantity)
                """);
        SQL.put(IntegrityCheck.C11, """
                SELECT 'DELIVERY_LINE' AS target_type, dl.id::text AS target_key,
                       dl.returned_quantity AS "returnedQuantity", coalesce(r.qty, 0) AS "returnedByRecords"
                FROM delivery.delivery_lines dl
                LEFT JOIN (
                    SELECT r.delivery_line_id, sum(r.quantity) AS qty
                    FROM delivery.delivery_returns r
                    JOIN inventory.stock_transactions t ON t.id = r.transaction_id AND t.status = 'POSTED'
                    WHERE r.delivery_line_id IS NOT NULL
                      AND NOT EXISTS (SELECT 1 FROM inventory.stock_transactions x
                                      WHERE x.related_transaction_id = t.id AND x.status = 'POSTED'
                                        AND x.transaction_type = 'REVERSAL')
                    GROUP BY r.delivery_line_id) r ON r.delivery_line_id = dl.id
                WHERE dl.returned_quantity <> coalesce(r.qty, 0)
                """);
        SQL.put(IntegrityCheck.C12, """
                WITH pos AS (
                    SELECT e.equipment_id, e.location_id, e.stock_condition, e.owner_type, e.owner_partner_id,
                           sum(e.quantity_delta) AS qty
                    FROM inventory.ledger_entries e
                    JOIN inventory.stock_transactions t ON t.id = e.transaction_id AND t.status = 'POSTED'
                    WHERE e.equipment_id IS NOT NULL
                    GROUP BY 1, 2, 3, 4, 5 HAVING sum(e.quantity_delta) <> 0
                ), expect AS (
                    SELECT q.id, q.status, q.current_location_id, q.owner_type, q.owner_partner_id,
                           CASE q.status WHEN 'IN_STOCK'       THEN 'INTERNAL/AVAILABLE'
                                         WHEN 'INSPECTION'     THEN 'INTERNAL/INSPECTION'
                                         WHEN 'DEFECTIVE'      THEN 'INTERNAL/DEFECTIVE'
                                         WHEN 'IN_REPAIR'      THEN 'REPAIR/IN_REPAIR'
                                         WHEN 'LOANED_OUT'     THEN 'LOAN_OUT/*'
                                         WHEN 'TEMP_INSTALLED' THEN 'CUSTOMER_SITE/*'
                                         ELSE 'NONE' END AS place
                    FROM equipment.equipment q
                )
                SELECT DISTINCT ON (x.id) 'EQUIPMENT' AS target_type, x.id::text AS target_key, x.status AS "status",
                       x.place AS "expectedPlace", loc.location_type AS "locationType", p.stock_condition AS "stockCondition",
                       p.qty AS "quantity"
                FROM expect x
                LEFT JOIN pos p ON p.equipment_id = x.id
                LEFT JOIN warehouse.locations loc ON loc.id = p.location_id
                WHERE (x.place = 'NONE' AND p.equipment_id IS NOT NULL)
                   OR (x.place <> 'NONE' AND (p.equipment_id IS NULL OR p.qty <> 1
                        OR loc.location_type <> split_part(x.place, '/', 1)
                        OR (split_part(x.place, '/', 2) <> '*' AND p.stock_condition <> split_part(x.place, '/', 2))
                        OR p.location_id IS DISTINCT FROM x.current_location_id
                        OR p.owner_type <> x.owner_type
                        OR p.owner_partner_id IS DISTINCT FROM x.owner_partner_id))
                ORDER BY x.id
                """);
        SQL.put(IntegrityCheck.C13, """
                SELECT 'LOAN_LINE' AS target_type, ll.id::text AS target_key, ll.settled_quantity AS "settledQuantity",
                       coalesce(sum(st.quantity) FILTER (WHERE st.status = 'POSTED'), 0) AS "settledByRecords"
                FROM loan.loan_lines ll
                LEFT JOIN loan.loan_settlements st ON st.loan_line_id = ll.id
                GROUP BY ll.id, ll.settled_quantity
                HAVING ll.settled_quantity <> coalesce(sum(st.quantity) FILTER (WHERE st.status = 'POSTED'), 0)
                """);
        SQL.put(IntegrityCheck.C14, """
                WITH r AS (
                    SELECT product_id, sum(quantity - consumed_quantity) AS q
                    FROM allocation.allocations
                    WHERE status = 'ACTIVE' AND source_type = 'RECEIVED'
                    GROUP BY product_id
                ), i AS (
                    SELECT b.product_id, sum(b.quantity) AS q
                    FROM inventory.stock_balances b
                    JOIN warehouse.locations l ON l.id = b.location_id
                    WHERE l.location_type = 'INTERNAL' AND b.stock_condition = 'INSPECTION'
                    GROUP BY b.product_id
                )
                SELECT 'PRODUCT' AS target_type, r.product_id::text AS target_key,
                       r.q AS "receivedAllocated", coalesce(i.q, 0) AS "inspectionStock"
                FROM r LEFT JOIN i ON i.product_id = r.product_id
                WHERE r.q > coalesce(i.q, 0)
                """);
        SQL.put(IntegrityCheck.C15, """
                SELECT 'LOAN_LINE' AS target_type, id::text AS target_key, moved_quantity AS "movedQuantity",
                       settled_quantity AS "settledQuantity"
                FROM loan.loan_lines
                WHERE settled_quantity > moved_quantity
                """);
        SQL.put(IntegrityCheck.C16, """
                WITH p AS (
                    SELECT period, snapshot_version,
                           (to_date(period, 'YYYY-MM') + interval '1 month' - interval '1 day')::date AS last_day
                    FROM inventory.period_closings WHERE status = 'CLOSED'
                ), s AS (
                    SELECT ms.period, ms.product_id, ms.location_id, ms.stock_condition, ms.owner_type, ms.owner_partner_id,
                           ms.quantity
                    FROM inventory.monthly_stock_snapshots ms
                    JOIN p ON p.period = ms.period AND p.snapshot_version = ms.snapshot_version
                ), l AS (
                    SELECT p.period, e.product_id, e.location_id, e.stock_condition, e.owner_type, e.owner_partner_id,
                           sum(e.quantity_delta) AS qty
                    FROM p JOIN inventory.ledger_entries e ON e.business_date <= p.last_day
                    GROUP BY p.period, e.product_id, e.location_id, e.stock_condition, e.owner_type, e.owner_partner_id
                    HAVING sum(e.quantity_delta) <> 0
                ), k AS (
                    SELECT coalesce(s.period, l.period) AS period,
                           coalesce(s.product_id, l.product_id) AS product_id,
                           coalesce(s.location_id, l.location_id) AS location_id,
                           coalesce(s.stock_condition, l.stock_condition) AS stock_condition,
                           coalesce(s.owner_type, l.owner_type) AS owner_type,
                           coalesce(s.owner_partner_id, l.owner_partner_id) AS owner_partner_id,
                           coalesce(s.quantity, 0) AS snapshot_qty, coalesce(l.qty, 0) AS ledger_qty
                    FROM s FULL JOIN l ON l.period = s.period AND l.product_id = s.product_id AND l.location_id = s.location_id
                                      AND l.stock_condition = s.stock_condition AND l.owner_type = s.owner_type
                                      AND l.owner_partner_id IS NOT DISTINCT FROM s.owner_partner_id
                )
                SELECT 'PERIOD_STOCK_KEY' AS target_type, k.period || '|' || %s AS target_key, k.period AS "period",
                       k.product_id AS "productId", k.location_id AS "locationId", k.stock_condition AS "stockCondition",
                       k.owner_type AS "ownerType", k.owner_partner_id AS "ownerPartnerId",
                       k.snapshot_qty AS "snapshotQuantity", k.ledger_qty AS "ledgerQuantity"
                FROM k
                WHERE k.snapshot_qty <> k.ledger_qty
                """.formatted(STOCK_KEY.formatted("k")));
    }

    private final JdbcClient jdbc;

    JdbcIntegrityResults(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockRun() {
        jdbc.sql("SELECT pg_advisory_xact_lock(:cls, 0)")
                .param("cls", LOCK_CLASS)
                .query()
                .listOfRows();
    }

    @Override
    public long record(IntegrityCheck check) {
        // 같은 트랜잭션 안에서 now()는 같으므로, 이번에 찾은 행은 last_found_at = now()가 된다(resolveMissing이 이것으로 가른다)
        return jdbc.sql("""
                        WITH found AS (
                            SELECT DISTINCT ON (q.target_type, q.target_key)
                                   q.target_type, q.target_key, to_jsonb(q) - 'target_type' - 'target_key' AS detail
                            FROM (%s) q
                            ORDER BY q.target_type, q.target_key
                        ), saved AS (
                            INSERT INTO admin.integrity_check_results
                                (check_code, target_type, target_key, detail, first_found_at, last_found_at)
                            SELECT :code, target_type, target_key, detail, now(), now() FROM found
                            ON CONFLICT (check_code, target_type, target_key) WHERE resolved_at IS NULL
                            DO UPDATE SET last_found_at = EXCLUDED.last_found_at, detail = EXCLUDED.detail
                            RETURNING (xmax = 0) AS inserted
                        )
                        SELECT count(*) FILTER (WHERE inserted) FROM saved
                        """.formatted(SQL.get(check)))
                .param("code", check.name())
                .query(Long.class)
                .single();
    }

    @Override
    public long resolveMissing() {
        return jdbc.sql("""
                        UPDATE admin.integrity_check_results SET resolved_at = now()
                        WHERE resolved_at IS NULL AND last_found_at < now()
                        """).update();
    }

    @Override
    public long openCount() {
        return jdbc.sql("SELECT count(*) FROM admin.integrity_check_results WHERE resolved_at IS NULL")
                .query(Long.class)
                .single();
    }
}
