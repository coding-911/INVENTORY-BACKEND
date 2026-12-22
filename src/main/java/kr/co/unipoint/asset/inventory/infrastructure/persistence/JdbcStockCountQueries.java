package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.CategoryRef;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;
import kr.co.unipoint.asset.inventory.application.StockCountFilter;
import kr.co.unipoint.asset.inventory.application.StockCountQueries;
import kr.co.unipoint.asset.inventory.application.StockCountView;
import kr.co.unipoint.asset.inventory.application.StockCountView.LineView;
import kr.co.unipoint.asset.inventory.application.StockCountView.ScopeView;
import kr.co.unipoint.asset.inventory.application.StockCountView.SerialView;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.SerialResult;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 실사 화면의 읽기 (테이블 정의서 4.5). 사람·제품·위치·거래처 이름은 아래 모듈 테이블을 JOIN해 읽는다(규칙 7). 인덱스: 목록 기본 정렬 {@code
 * ix_stock_counts_base_date}, 범위·품목·시리얼은 {@code count_id} 인덱스.
 */
@Component
class JdbcStockCountQueries implements StockCountQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    static final SortColumns SORT = new SortColumns(
            Map.of("baseDate", "sc.base_date", "countNo", "sc.count_no", "status", "sc.status"), "sc.id");

    private static final String COLUMNS = """
            SELECT sc.id, sc.count_no, sc.base_date, sc.assignee_id, au.name AS assignee_name, sc.status,
                   sc.started_at, sc.approved_by, pu.name AS approved_by_name, sc.approved_at, sc.adjustment_transaction_id,
                   sc.note, sc.created_by, cu.name AS created_by_name, sc.created_at, sc.version
            """;

    private static final String FROM = """
            FROM inventory.stock_counts sc
            LEFT JOIN auth.users au ON au.id = sc.assignee_id
            LEFT JOIN auth.users pu ON pu.id = sc.approved_by
            LEFT JOIN auth.users cu ON cu.id = sc.created_by
            WHERE TRUE
            """;

    private final JdbcClient jdbc;

    JdbcStockCountQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<StockCountView> find(StockCountFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (!filter.statuses().isEmpty()) {
            conditions.add("sc.status IN (:statuses)");
            params.put(
                    "statuses",
                    filter.statuses().stream().map(StockCountStatus::name).toList());
        }
        if (filter.assigneeId() != null) {
            conditions.add("sc.assignee_id = :assigneeId");
            params.put("assigneeId", filter.assigneeId());
        }
        if (filter.baseDateFrom() != null) {
            conditions.add("sc.base_date >= :from");
            params.put("from", filter.baseDateFrom());
        }
        if (filter.baseDateTo() != null) {
            conditions.add("sc.base_date <= :to");
            params.put("to", filter.baseDateTo());
        }
        List<String> scopeConditions = new ArrayList<>();
        if (filter.warehouseId() != null) {
            scopeConditions.add(StockCountScopeSql.touchesWarehouse("s", ":warehouseId"));
            params.put("warehouseId", filter.warehouseId());
        }
        if (filter.locationId() != null) {
            scopeConditions.add(StockCountScopeSql.coversLocation("s", ":locationId"));
            params.put("locationId", filter.locationId());
        }
        if (filter.categoryId() != null) {
            scopeConditions.add(StockCountScopeSql.touchesCategory("s", ":categoryId"));
            params.put("categoryId", filter.categoryId());
        }
        if (filter.productId() != null) {
            scopeConditions.add(StockCountScopeSql.coversProduct("s", ":productId"));
            params.put("productId", filter.productId());
        }
        if (!scopeConditions.isEmpty()) {
            conditions.add("EXISTS (SELECT 1 FROM inventory.stock_count_scopes s WHERE s.count_id = sc.id AND "
                    + String.join(" AND ", scopeConditions) + ")");
        }
        if (filter.countNo() != null) {
            conditions.add("sc.count_no ILIKE :countNo ESCAPE '\\'");
            params.put("countNo", "%" + escapeLike(filter.countNo()) + "%");
            params.put("exact", filter.countNo());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        long total = jdbc.sql("SELECT count(*) " + FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(Sort.Direction.DESC, "baseDate");
        List<StockCountView> items = jdbc.sql(COLUMNS + FROM + where
                        + SORT.orderBy(sort, filter.countNo() == null ? null : "lower(sc.count_no) = lower(:exact)")
                        + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, n) -> count(rs))
                .list();
        Map<UUID, List<ScopeView>> scopes =
                scopes(items.stream().map(StockCountView::id).toList());
        return new PageImpl<>(
                items.stream()
                        .map(c -> c.withItems(scopes.getOrDefault(c.id(), List.of()), null))
                        .toList(),
                pageable,
                total);
    }

    @Override
    public Optional<StockCountView> findOne(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "AND sc.id = :id")
                .param("id", id)
                .query((rs, n) -> count(rs))
                .optional()
                .map(c -> c.withItems(scopes(List.of(id)).getOrDefault(id, List.of()), lines(id)));
    }

    private Map<UUID, List<ScopeView>> scopes(List<UUID> countIds) {
        Map<UUID, List<ScopeView>> result = new LinkedHashMap<>();
        if (countIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT s.count_id, s.warehouse_id, w.warehouse_code, w.warehouse_name,
                               s.location_id, l.location_code, l.location_name, l.location_type,
                               s.category_id, c.code AS category_code, c.name AS category_name,
                               s.product_id, p.item_code, p.product_name, p.unit
                        FROM inventory.stock_count_scopes s
                        LEFT JOIN warehouse.warehouses w ON w.id = s.warehouse_id
                        LEFT JOIN warehouse.locations l ON l.id = s.location_id
                        LEFT JOIN product.product_categories c ON c.id = s.category_id
                        LEFT JOIN product.products p ON p.id = s.product_id
                        WHERE s.count_id IN (:ids)
                        ORDER BY s.count_id, s.id
                        """)
                .param("ids", countIds)
                .query((rs, n) -> {
                    UUID warehouseId = rs.getObject("warehouse_id", UUID.class);
                    UUID locationId = rs.getObject("location_id", UUID.class);
                    UUID categoryId = rs.getObject("category_id", UUID.class);
                    UUID productId = rs.getObject("product_id", UUID.class);
                    result.computeIfAbsent(rs.getObject("count_id", UUID.class), k -> new ArrayList<>())
                            .add(new ScopeView(
                                    warehouseId == null
                                            ? null
                                            : new WarehouseRef(
                                                    warehouseId,
                                                    rs.getString("warehouse_code"),
                                                    rs.getString("warehouse_name")),
                                    locationId == null ? null : location(rs),
                                    categoryId == null
                                            ? null
                                            : new CategoryRef(
                                                    categoryId,
                                                    rs.getString("category_code"),
                                                    rs.getString("category_name")),
                                    productId == null ? null : product(rs)));
                    return null;
                })
                .list();
        return result;
    }

    private List<LineView> lines(UUID countId) {
        Map<UUID, List<SerialView>> serials = new HashMap<>();
        jdbc.sql("""
                        SELECT line_id, serial_no, equipment_id, result FROM inventory.stock_count_serials
                        WHERE count_id = :countId
                        ORDER BY line_id, CASE result WHEN 'MATCHED' THEN 2 ELSE 1 END, serial_no, id
                        """)
                .param("countId", countId)
                .query((rs, n) -> {
                    String serialNo = rs.getString("serial_no");
                    serials.computeIfAbsent(rs.getObject("line_id", UUID.class), k -> new ArrayList<>())
                            .add(new SerialView(
                                    serialNo.isEmpty() ? null : serialNo,
                                    rs.getObject("equipment_id", UUID.class),
                                    SerialResult.valueOf(rs.getString("result"))));
                    return null;
                })
                .list();
        return jdbc.sql("""
                        SELECT cl.id, cl.product_id, p.item_code, p.product_name, p.unit, p.serial_managed,
                               cl.location_id, l.location_code, l.location_name, l.location_type,
                               cl.stock_condition, cl.owner_type, cl.owner_partner_id, op.partner_name AS owner_partner_name,
                               cl.book_quantity, cl.counted_quantity, cl.recounted, cl.note
                        FROM inventory.stock_count_lines cl
                        JOIN product.products p ON p.id = cl.product_id
                        JOIN warehouse.locations l ON l.id = cl.location_id
                        LEFT JOIN partner.partners op ON op.id = cl.owner_partner_id
                        WHERE cl.count_id = :countId
                        ORDER BY l.location_code, p.item_code, cl.stock_condition, cl.owner_type, cl.id
                        """)
                .param("countId", countId)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    int book = rs.getInt("book_quantity");
                    Integer counted = rs.getObject("counted_quantity", Integer.class);
                    UUID ownerPartnerId = rs.getObject("owner_partner_id", UUID.class);
                    return new LineView(
                            id,
                            product(rs),
                            rs.getBoolean("serial_managed"),
                            location(rs),
                            StockCondition.valueOf(rs.getString("stock_condition")),
                            OwnerType.valueOf(rs.getString("owner_type")),
                            ownerPartnerId == null
                                    ? null
                                    : new PartnerRef(ownerPartnerId, rs.getString("owner_partner_name")),
                            book,
                            counted,
                            counted == null ? null : counted - book,
                            rs.getBoolean("recounted"),
                            rs.getString("note"),
                            serials.getOrDefault(id, List.of()));
                })
                .list();
    }

    private static StockCountView count(ResultSet rs) throws SQLException {
        return new StockCountView(
                rs.getObject("id", UUID.class),
                rs.getString("count_no"),
                null,
                rs.getObject("base_date", LocalDate.class),
                user(rs, "assignee_id", "assignee_name"),
                StockCountStatus.valueOf(rs.getString("status")),
                seoul(rs.getObject("started_at", OffsetDateTime.class)),
                user(rs, "approved_by", "approved_by_name"),
                seoul(rs.getObject("approved_at", OffsetDateTime.class)),
                rs.getObject("adjustment_transaction_id", UUID.class),
                rs.getString("note"),
                user(rs, "created_by", "created_by_name"),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                null,
                null,
                false,
                rs.getInt("version"));
    }

    private static ProductRef product(ResultSet rs) throws SQLException {
        return new ProductRef(
                rs.getObject("product_id", UUID.class),
                rs.getString("item_code"),
                rs.getString("product_name"),
                rs.getString("unit"));
    }

    private static LocationRef location(ResultSet rs) throws SQLException {
        return new LocationRef(
                rs.getObject("location_id", UUID.class),
                rs.getString("location_code"),
                rs.getString("location_name"),
                rs.getString("location_type"));
    }

    private static UserRef user(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new UserRef(id, rs.getString(nameColumn));
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
