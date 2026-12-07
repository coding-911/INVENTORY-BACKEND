package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.StockCountItems;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link StockCountItems} 구현. 여러 행은 배열 파라미터를 펼쳐 한 문장으로 읽고 쓴다. 인덱스: {@code ix_stock_count_scopes_count_id}·{@code
 * location_id}·{@code product_id}·{@code warehouse_id}·{@code category_id}, {@code ix_stock_count_lines_count_id}, {@code ix_stock_count_serials_count_id}·{@code line_id}, 재고
 * 행은 {@code ix_stock_balances_product_id}·{@code location_id}.
 */
@Component
class JdbcStockCountItems implements StockCountItems {

    private static final String KEY_ORDER =
            "product_id, location_id, stock_condition, owner_type, owner_partner_id NULLS FIRST";

    private final JdbcClient jdbc;

    JdbcStockCountItems(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void saveScopes(UUID countId, List<Scope> scopes) {
        jdbc.sql("""
                        INSERT INTO inventory.stock_count_scopes (count_id, warehouse_id, location_id, category_id, product_id)
                        SELECT :countId, n.w, n.l, n.c, n.p
                        FROM unnest(CAST(:w AS uuid[]), CAST(:l AS uuid[]), CAST(:c AS uuid[]), CAST(:p AS uuid[])) AS n(w, l, c, p)
                        """)
                .param("countId", countId)
                .param(
                        "w",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::warehouseId).toList()))
                .param(
                        "c",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::categoryId).toList()))
                .param(
                        "l",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::locationId).toList()))
                .param(
                        "p",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::productId).toList()))
                .update();
    }

    @Override
    public List<Scope> scopes(UUID countId) {
        return jdbc.sql("""
                        SELECT warehouse_id, location_id, category_id, product_id FROM inventory.stock_count_scopes
                        WHERE count_id = :countId ORDER BY id
                        """)
                .param("countId", countId)
                .query((rs, n) -> new Scope(
                        rs.getObject("warehouse_id", UUID.class),
                        rs.getObject("location_id", UUID.class),
                        rs.getObject("category_id", UUID.class),
                        rs.getObject("product_id", UUID.class)))
                .list();
    }

    @Override
    public void serializeStarts() {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('inventory.stock_counts.start'))")
                .query((rs, n) -> null)
                .list();
    }

    @Override
    public List<String> overlappingCounts(List<Scope> scopes, UUID exceptCountId) {
        return jdbc.sql("""
                        SELECT DISTINCT sc.count_no
                        FROM inventory.stock_counts sc
                        JOIN inventory.stock_count_scopes s ON s.count_id = sc.id
                        JOIN unnest(CAST(:w AS uuid[]), CAST(:l AS uuid[]), CAST(:c AS uuid[]), CAST(:p AS uuid[])) AS n(w, l, c, p)
                          ON (s.warehouse_id IS NULL AND s.location_id IS NULL OR n.w IS NULL AND n.l IS NULL
                              OR s.location_id = n.l OR s.warehouse_id = n.w
                              OR s.warehouse_id = (SELECT x.warehouse_id FROM warehouse.locations x WHERE x.id = n.l)
                              OR n.w = (SELECT x.warehouse_id FROM warehouse.locations x WHERE x.id = s.location_id))
                         AND (s.category_id IS NULL AND s.product_id IS NULL OR n.c IS NULL AND n.p IS NULL
                              OR s.product_id = n.p OR s.category_id = n.c
                              OR s.category_id = (SELECT x.category_id FROM product.products x WHERE x.id = n.p)
                              OR n.c = (SELECT x.category_id FROM product.products x WHERE x.id = s.product_id))
                        WHERE sc.status IN ('IN_PROGRESS', 'REVIEW') AND sc.id IS DISTINCT FROM CAST(:except AS uuid)
                        ORDER BY sc.count_no
                        """)
                .param(
                        "w",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::warehouseId).toList()))
                .param(
                        "c",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::categoryId).toList()))
                .param(
                        "l",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::locationId).toList()))
                .param(
                        "p",
                        StockKeyParams.strings(
                                scopes.stream().map(Scope::productId).toList()))
                .param("except", exceptCountId == null ? null : exceptCountId.toString())
                .query(String.class)
                .list();
    }

    @Override
    public Map<StockKey, Integer> lockBook(UUID countId) {
        Map<StockKey, Integer> result = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT b.product_id, b.location_id, b.stock_condition, b.owner_type, b.owner_partner_id, b.quantity
                        FROM inventory.stock_balances b
                        JOIN warehouse.locations l ON l.id = b.location_id AND l.location_type = 'INTERNAL'
                        JOIN product.products p ON p.id = b.product_id
                        WHERE EXISTS (SELECT 1 FROM inventory.stock_count_scopes s WHERE s.count_id = :countId AND %s)
                        ORDER BY b.%s
                        FOR UPDATE OF b FOR SHARE OF p
                        """.formatted(
                                StockCountScopeSql.covers("s", "b.product_id", "b.location_id"),
                                KEY_ORDER.replace(", ", ", b.")))
                .param("countId", countId)
                .query((rs, n) -> {
                    int quantity = rs.getInt("quantity");
                    if (quantity > 0) {
                        result.put(StockKeyParams.read(rs), quantity);
                    }
                    return null;
                })
                .list();
        return result;
    }

    @Override
    public Map<StockKey, UUID> insertLines(UUID countId, List<NewLine> lines) {
        Map<StockKey, UUID> ids = new LinkedHashMap<>();
        if (lines.isEmpty()) {
            return ids;
        }
        List<StockKey> keys = lines.stream().map(NewLine::key).toList();
        StockKeyParams.bind(jdbc.sql("""
                                INSERT INTO inventory.stock_count_lines
                                    (count_id, product_id, location_id, stock_condition, owner_type, owner_partner_id, book_quantity)
                                SELECT :countId, k.p, k.l, k.c, k.o, k.op, k.q
                                FROM unnest(CAST(:p AS uuid[]), CAST(:l AS uuid[]), CAST(:c AS text[]), CAST(:o AS text[]),
                                            CAST(:op AS uuid[]), CAST(:q AS integer[])) AS k(p, l, c, o, op, q)
                                RETURNING id, product_id, location_id, stock_condition, owner_type, owner_partner_id
                                """), keys)
                .param("countId", countId)
                .param(
                        "q",
                        lines.stream()
                                .map(l -> Integer.toString(l.bookQuantity()))
                                .toArray(String[]::new))
                .query((rs, n) -> ids.put(StockKeyParams.read(rs), rs.getObject("id", UUID.class)))
                .list();
        return ids;
    }

    @Override
    public List<Line> lines(UUID countId) {
        return jdbc.sql("""
                        SELECT id, product_id, location_id, stock_condition, owner_type, owner_partner_id, book_quantity,
                               counted_quantity, recounted, note
                        FROM inventory.stock_count_lines WHERE count_id = :countId
                        ORDER BY %s
                        """.formatted(KEY_ORDER))
                .param("countId", countId)
                .query((rs, n) -> new Line(
                        rs.getObject("id", UUID.class),
                        StockKeyParams.read(rs),
                        rs.getInt("book_quantity"),
                        rs.getObject("counted_quantity", Integer.class),
                        rs.getBoolean("recounted"),
                        rs.getString("note")))
                .list();
    }

    @Override
    public void updateCounts(List<Count> counts) {
        if (counts.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        UPDATE inventory.stock_count_lines cl
                        SET counted_quantity = n.q, recounted = n.r, note = n.note
                        FROM unnest(CAST(:ids AS uuid[]), CAST(:q AS integer[]), CAST(:r AS boolean[]), CAST(:notes AS text[]))
                             AS n(id, q, r, note)
                        WHERE cl.id = n.id
                        """)
                .param(
                        "ids",
                        StockKeyParams.strings(
                                counts.stream().map(Count::lineId).toList()))
                .param(
                        "q",
                        counts.stream()
                                .map(c -> Integer.toString(c.countedQuantity()))
                                .toArray(String[]::new))
                .param(
                        "r",
                        counts.stream()
                                .map(c -> Boolean.toString(c.recounted()))
                                .toArray(String[]::new))
                .param("notes", counts.stream().map(Count::note).toArray(String[]::new))
                .update();
    }

    @Override
    public void replaceSerials(UUID countId, Collection<UUID> lineIds, List<Serial> serials) {
        if (lineIds.isEmpty()) {
            return;
        }
        jdbc.sql("DELETE FROM inventory.stock_count_serials WHERE line_id = ANY(CAST(:ids AS uuid[]))")
                .param("ids", StockKeyParams.strings(List.copyOf(lineIds)))
                .update();
        if (serials.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO inventory.stock_count_serials (count_id, line_id, serial_no, equipment_id, result)
                        SELECT :countId, n.line_id, n.serial_no, n.equipment_id, n.result
                        FROM unnest(CAST(:lines AS uuid[]), CAST(:serials AS text[]), CAST(:equipment AS uuid[]),
                                    CAST(:results AS text[])) AS n(line_id, serial_no, equipment_id, result)
                        """)
                .param("countId", countId)
                .param(
                        "lines",
                        StockKeyParams.strings(
                                serials.stream().map(Serial::lineId).toList()))
                .param("serials", serials.stream().map(Serial::serialNo).toArray(String[]::new))
                .param(
                        "equipment",
                        StockKeyParams.strings(
                                serials.stream().map(Serial::equipmentId).toList()))
                .param("results", serials.stream().map(s -> s.result().name()).toArray(String[]::new))
                .update();
    }

    @Override
    public List<Serial> serials(UUID countId) {
        return jdbc.sql("""
                        SELECT line_id, serial_no, equipment_id, result FROM inventory.stock_count_serials
                        WHERE count_id = :countId ORDER BY line_id, result, serial_no, id
                        """)
                .param("countId", countId)
                .query((rs, n) -> new Serial(
                        rs.getObject("line_id", UUID.class),
                        rs.getString("serial_no"),
                        rs.getObject("equipment_id", UUID.class),
                        SerialResult.valueOf(rs.getString("result"))))
                .list();
    }

    @Override
    public List<Covered> covering(Collection<StockKey> keys) {
        if (keys.isEmpty()) {
            return List.of();
        }
        return StockKeyParams.bind(
                        jdbc.sql("""
                                SELECT DISTINCT sc.id, sc.status, k.p AS product_id, k.l AS location_id, k.c AS stock_condition,
                                       k.o AS owner_type, k.op AS owner_partner_id
                                FROM %s AS k(p, l, c, o, op)
                                JOIN warehouse.locations loc ON loc.id = k.l AND loc.location_type = 'INTERNAL'
                                JOIN inventory.stock_count_scopes s ON %s
                                JOIN inventory.stock_counts sc ON sc.id = s.count_id AND sc.status IN ('IN_PROGRESS', 'REVIEW')
                                """.formatted(StockKeyParams.UNNEST, StockCountScopeSql.covers("s", "k.p", "k.l"))),
                        keys)
                .query((rs, n) -> new Covered(
                        rs.getObject("id", UUID.class),
                        StockCountStatus.valueOf(rs.getString("status")),
                        StockKeyParams.read(rs)))
                .list();
    }

    @Override
    public Set<StockKey> covered(UUID countId, Collection<StockKey> keys) {
        if (keys.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(StockKeyParams.bind(
                        jdbc.sql("""
                                SELECT DISTINCT k.p AS product_id, k.l AS location_id, k.c AS stock_condition, k.o AS owner_type,
                                       k.op AS owner_partner_id
                                FROM %s AS k(p, l, c, o, op)
                                JOIN warehouse.locations loc ON loc.id = k.l AND loc.location_type = 'INTERNAL'
                                JOIN inventory.stock_count_scopes s ON s.count_id = :countId AND %s
                                """.formatted(StockKeyParams.UNNEST, StockCountScopeSql.covers("s", "k.p", "k.l"))),
                        keys)
                .param("countId", countId)
                .query((rs, n) -> StockKeyParams.read(rs))
                .list());
    }

    @Override
    public void addToBook(UUID countId, StockKey key, int delta) {
        int updated = StockKeyParams.bind(
                        jdbc.sql("""
                                UPDATE inventory.stock_count_lines cl SET book_quantity = cl.book_quantity + :d
                                FROM %s AS k(p, l, c, o, op)
                                WHERE cl.count_id = :countId AND %s
                                """.formatted(StockKeyParams.UNNEST, StockKeyParams.matches("cl"))), List.of(key))
                .param("countId", countId)
                .param("d", delta)
                .update();
        if (updated == 0) {
            insertLines(countId, List.of(new NewLine(key, delta)));
        }
    }

    @Override
    public void clearCounts(UUID countId, Collection<UUID> productIds) {
        String[] products = StockKeyParams.strings(List.copyOf(productIds));
        jdbc.sql("""
                        DELETE FROM inventory.stock_count_serials
                        WHERE line_id IN (SELECT id FROM inventory.stock_count_lines
                                          WHERE count_id = :countId AND product_id = ANY(CAST(:p AS uuid[])))
                        """).param("countId", countId).param("p", products).update();
        jdbc.sql("""
                        UPDATE inventory.stock_count_lines SET counted_quantity = NULL, recounted = false
                        WHERE count_id = :countId AND product_id = ANY(CAST(:p AS uuid[]))
                        """).param("countId", countId).param("p", products).update();
    }

    @Override
    public void reopen(UUID countId) {
        jdbc.sql("""
                        UPDATE inventory.stock_counts SET status = 'IN_PROGRESS', version = version + 1, updated_at = now()
                        WHERE id = :id AND status = 'REVIEW'
                        """).param("id", countId).update();
    }
}
