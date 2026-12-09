package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords.LaterTransaction;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting.DailyDelta;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link InventoryRecords} 구현. 지난 날짜 검사는 {@code ix_ledger_entries_product_id_location_id_stock_condition_o}(재고 키 + 업무 날짜)를
 * 쓴다.
 */
@Component
class JdbcInventoryRecords implements InventoryRecords {

    private final JdbcClient jdbc;

    JdbcInventoryRecords(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean anyClosed() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM inventory.period_closings WHERE status = 'CLOSED')")
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean anyOpening() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM inventory.stock_transactions WHERE transaction_type = 'OPENING')")
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<LocalDate> lockCutoverDate() {
        return jdbc.sql("SELECT cutover_date FROM inventory.cutover WHERE id = 1 FOR SHARE")
                .query((rs, n) -> rs.getObject("cutover_date", LocalDate.class))
                .optional();
    }

    @Override
    public List<String> countingNumbers(Collection<StockKey> keys) {
        if (keys.isEmpty()) {
            return List.of();
        }
        return StockKeyParams.bind(
                        jdbc.sql("""
                                SELECT DISTINCT sc.count_no
                                FROM inventory.stock_counts sc
                                JOIN inventory.stock_count_scopes s ON s.count_id = sc.id
                                JOIN %s AS k(p, l, c, o, op) ON %s
                                JOIN warehouse.locations loc ON loc.id = k.l AND loc.location_type = 'INTERNAL'
                                WHERE sc.status IN ('IN_PROGRESS', 'REVIEW')
                                ORDER BY sc.count_no
                                """.formatted(StockKeyParams.UNNEST, StockCountScopeSql.covers("s", "k.p", "k.l"))),
                        keys)
                .query(String.class)
                .list();
    }

    @Override
    public Map<StockKey, List<DailyDelta>> laterDeltas(Collection<StockKey> keys, LocalDate after) {
        Map<StockKey, List<DailyDelta>> result = new LinkedHashMap<>();
        if (keys.isEmpty()) {
            return result;
        }
        StockKeyParams.bind(jdbc.sql("""
                                SELECT e.product_id, e.location_id, e.stock_condition, e.owner_type, e.owner_partner_id,
                                       e.business_date, sum(e.quantity_delta) AS quantity
                                FROM inventory.ledger_entries e
                                JOIN %s AS k(p, l, c, o, op) ON %s
                                WHERE e.business_date > :after
                                GROUP BY e.product_id, e.location_id, e.stock_condition, e.owner_type, e.owner_partner_id,
                                         e.business_date
                                ORDER BY e.business_date
                                """.formatted(StockKeyParams.UNNEST, StockKeyParams.matches("e"))), keys)
                .param("after", after)
                .query((rs, n) -> {
                    result.computeIfAbsent(StockKeyParams.read(rs), k -> new ArrayList<>())
                            .add(new DailyDelta(rs.getObject("business_date", LocalDate.class), rs.getInt("quantity")));
                    return null;
                })
                .list();
        return result;
    }

    @Override
    public List<LaterTransaction> laterEquipmentTransactions(UUID transactionId, Collection<UUID> equipmentIds) {
        if (equipmentIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT DISTINCT t.id, t.transaction_no, t.transaction_type
                        FROM inventory.ledger_entries e
                        JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                        WHERE e.equipment_id IN (:equipmentIds)
                          AND e.transaction_id <> :transactionId
                          AND t.created_at > (SELECT created_at FROM inventory.stock_transactions WHERE id = :transactionId)
                          AND e.reversal_of_entry_id IS NULL
                          AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
                        ORDER BY t.transaction_no
                        """)
                .param("equipmentIds", equipmentIds)
                .param("transactionId", transactionId)
                .query((rs, n) -> new LaterTransaction(
                        rs.getObject("id", UUID.class),
                        rs.getString("transaction_no"),
                        rs.getString("transaction_type")))
                .list();
    }

    @Override
    public List<OwnedProduct> issuedOwners(UUID transactionId, UUID productId) {
        return jdbc.sql("""
                        SELECT DISTINCT owner_type, owner_partner_id
                        FROM inventory.ledger_entries
                        WHERE transaction_id = :tx AND product_id = :product AND quantity_delta < 0
                        """)
                .param("tx", transactionId)
                .param("product", productId)
                .query((rs, n) -> new OwnedProduct(
                        productId,
                        OwnerType.valueOf(rs.getString("owner_type")),
                        rs.getObject("owner_partner_id", UUID.class)))
                .list();
    }

    @Override
    public Map<UUID, Integer> receivedByTradeLine(Collection<UUID> tradeLineIds) {
        if (tradeLineIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Integer> result = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT trade_line_id, SUM(quantity_delta) AS quantity
                        FROM inventory.ledger_entries
                        WHERE trade_line_id IN (:ids)
                        GROUP BY trade_line_id
                        """).param("ids", tradeLineIds).query(rs -> {
            result.put(rs.getObject("trade_line_id", UUID.class), rs.getInt("quantity"));
        });
        return result;
    }

    @Override
    public Map<UUID, Integer> returnableFromUnplanned(UUID transactionId, Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Integer> result = new LinkedHashMap<>();
        jdbc.sql("""
                        WITH base AS (
                            SELECT e.id
                            FROM inventory.ledger_entries e
                            JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                            WHERE (e.transaction_id = :tx
                                   OR (t.transaction_type = 'SUPPLIER_RETURN'
                                       AND t.source_type = 'STOCK_TRANSACTION' AND t.source_id = :tx))
                              AND e.product_id IN (:products)
                        )
                        SELECT e.product_id, SUM(e.quantity_delta) AS quantity
                        FROM inventory.ledger_entries e
                        WHERE e.id IN (SELECT id FROM base) OR e.reversal_of_entry_id IN (SELECT id FROM base)
                        GROUP BY e.product_id
                        """).param("tx", transactionId).param("products", productIds).query(rs -> {
            result.put(rs.getObject("product_id", UUID.class), rs.getInt("quantity"));
        });
        return result;
    }

    @Override
    public Set<UUID> equipmentReceivedBy(Collection<UUID> equipmentIds, UUID tradeLineId, UUID transactionId) {
        if (equipmentIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT e.equipment_id
                        FROM inventory.ledger_entries e
                        WHERE e.equipment_id IN (:ids)
                          AND e.quantity_delta > 0
                          AND e.reversal_of_entry_id IS NULL
                          AND (CAST(:line AS uuid) IS NOT NULL AND e.trade_line_id = :line
                               OR CAST(:line AS uuid) IS NULL AND e.transaction_id = :tx)
                          AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
                        """)
                .param("ids", equipmentIds)
                .param("line", tradeLineId)
                .param("tx", transactionId)
                .query(UUID.class)
                .list());
    }

    @Override
    public Map<String, Object> stockKeyLabels(UUID productId, UUID locationId) {
        Map<String, Object> labels = new LinkedHashMap<>();
        jdbc.sql("SELECT item_code, product_name FROM product.products WHERE id = :id")
                .param("id", productId)
                .query(rs -> {
                    labels.put("itemCode", rs.getString("item_code"));
                    labels.put("productName", rs.getString("product_name"));
                });
        jdbc.sql("SELECT location_code, location_name FROM warehouse.locations WHERE id = :id")
                .param("id", locationId)
                .query(rs -> {
                    labels.put("locationCode", rs.getString("location_code"));
                    labels.put("locationName", rs.getString("location_name"));
                });
        return labels;
    }
}
