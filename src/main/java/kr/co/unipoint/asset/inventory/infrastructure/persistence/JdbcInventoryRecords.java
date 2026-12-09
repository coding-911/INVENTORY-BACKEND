package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
