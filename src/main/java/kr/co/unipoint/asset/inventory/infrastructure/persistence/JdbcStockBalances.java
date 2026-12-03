package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import kr.co.unipoint.asset.inventory.domain.StockBalances;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link StockBalances} 구현. 여러 키를 한 번에 만들고 잠근다. 잠그는 순서는 SQL의 {@code ORDER BY}(제품 → 위치 → 상태 → 소유)로 정해 모든 처리가 같은
 * 순서로 잠근다. 없는 키는 {@code ux_stock_balances_key}에 {@code ON CONFLICT DO NOTHING}으로 0을 넣고, 넣는 순서도 같게 한다.
 */
@Component
class JdbcStockBalances implements StockBalances {

    private static final String KEY_ORDER = "k.p, k.l, k.c, k.o, k.op NULLS FIRST";

    private final JdbcClient jdbc;

    JdbcStockBalances(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<StockKey, Integer> lock(Collection<StockKey> keys) {
        Map<StockKey, Integer> result = new LinkedHashMap<>();
        if (keys.isEmpty()) {
            return result;
        }
        List<StockKey> distinct = List.copyOf(new TreeSet<>(keys));
        StockKeyParams.bind(jdbc.sql("""
                                INSERT INTO inventory.stock_balances (product_id, location_id, stock_condition, owner_type, owner_partner_id)
                                SELECT k.p, k.l, k.c, k.o, k.op FROM %s AS k(p, l, c, o, op)
                                ORDER BY %s
                                ON CONFLICT ON CONSTRAINT ux_stock_balances_key DO NOTHING
                                """.formatted(StockKeyParams.UNNEST, KEY_ORDER)), distinct)
                .update();
        StockKeyParams.bind(
                        jdbc.sql("""
                                SELECT b.product_id, b.location_id, b.stock_condition, b.owner_type, b.owner_partner_id, b.quantity
                                FROM inventory.stock_balances b
                                JOIN %s AS k(p, l, c, o, op) ON %s
                                ORDER BY %s
                                FOR UPDATE OF b
                                """.formatted(StockKeyParams.UNNEST, StockKeyParams.matches("b"), KEY_ORDER)),
                        distinct)
                .query((rs, n) -> {
                    result.put(StockKeyParams.read(rs), rs.getInt("quantity"));
                    return null;
                })
                .list();
        return result;
    }

    @Override
    public void add(Map<StockKey, Integer> deltas) {
        Map<StockKey, Integer> changes = new LinkedHashMap<>();
        deltas.forEach((key, delta) -> {
            if (delta != 0) {
                changes.put(key, delta);
            }
        });
        if (changes.isEmpty()) {
            return;
        }
        List<StockKey> keys = List.copyOf(changes.keySet());
        StockKeyParams.bind(jdbc.sql("""
                                UPDATE inventory.stock_balances b
                                SET quantity = b.quantity + k.d, updated_at = now()
                                FROM unnest(CAST(:p AS uuid[]), CAST(:l AS uuid[]), CAST(:c AS text[]), CAST(:o AS text[]),
                                            CAST(:op AS uuid[]), CAST(:d AS integer[])) AS k(p, l, c, o, op, d)
                                WHERE %s
                                """.formatted(StockKeyParams.matches("b"))), keys)
                .param("d", keys.stream().map(k -> changes.get(k).toString()).toArray(String[]::new))
                .update();
    }
}
