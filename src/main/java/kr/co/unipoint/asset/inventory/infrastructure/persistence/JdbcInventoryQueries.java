package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.CutoverView;
import kr.co.unipoint.asset.inventory.application.InventoryQueries;
import kr.co.unipoint.asset.inventory.application.LedgerLineView;
import kr.co.unipoint.asset.inventory.application.Refs.CorrectedBy;
import kr.co.unipoint.asset.inventory.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.ReversedBy;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionQuantity;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionRef;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionSourceRef;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;
import kr.co.unipoint.asset.inventory.application.StockBalanceView;
import kr.co.unipoint.asset.inventory.application.StockFilter;
import kr.co.unipoint.asset.inventory.application.StockGrouping;
import kr.co.unipoint.asset.inventory.application.StockTransactionLineView;
import kr.co.unipoint.asset.inventory.application.StockTransactionView;
import kr.co.unipoint.asset.inventory.application.TransactionFilter;
import kr.co.unipoint.asset.inventory.application.WarehouseStockView;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 재고·처리 이력 화면의 읽기 (테이블 정의서 4.1·4.2). 제품·위치·창고·거래처·사용자 이름은 의존이 허용된 아래 모듈 테이블을 JOIN해 읽는다(규칙 7). 삭제된
 * 제품·위치·거래처도 지난 기록을 보이려고 그대로 JOIN한다.
 *
 * <p>인덱스: 재고 목록은 {@code ix_stock_balances_product_id}·{@code location_id}, 창고별 재고는 {@code
 * ix_locations_warehouse_id}·{@code ix_stock_balances_location_id}, 처리 묶음 목록은 {@code
 * ix_stock_transactions_business_date}(기본 정렬)와 줄 조건의 {@code ix_ledger_entries_product_id}·{@code location_id}·{@code
 * equipment_id}, 상세의 줄은 {@code ix_ledger_entries_transaction_id}, 취소 표시는 {@code ix_ledger_entries_reversal_of_entry_id}.
 */
@Component
class JdbcInventoryQueries implements InventoryQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String STOCK_FROM = """
            FROM inventory.stock_balances b
            JOIN product.products p ON p.id = b.product_id
            JOIN warehouse.locations l ON l.id = b.location_id
            LEFT JOIN warehouse.warehouses w ON w.id = l.warehouse_id
            LEFT JOIN partner.partners op ON op.id = b.owner_partner_id
            WHERE TRUE
            """;

    private static final String CONDITION_SUMS = """
            sum(b.quantity) FILTER (WHERE b.stock_condition = 'AVAILABLE') AS q_available,
            sum(b.quantity) FILTER (WHERE b.stock_condition = 'INSPECTION') AS q_inspection,
            sum(b.quantity) FILTER (WHERE b.stock_condition = 'DEFECTIVE') AS q_defective,
            sum(b.quantity) FILTER (WHERE b.stock_condition = 'IN_REPAIR') AS q_in_repair
            """;

    /** 재고 키마다 한 줄일 때 정렬할 수 있는 항목. */
    static final SortColumns STOCK_SORT = new SortColumns(
            Map.of(
                    "itemCode", "p.item_code",
                    "productName", "p.product_name",
                    "locationCode", "l.location_code",
                    "stockCondition", "b.stock_condition",
                    "quantity", "b.quantity"),
            "b.id");

    static final SortColumns PRODUCT_SORT = new SortColumns(
            Map.of("itemCode", "p.item_code", "productName", "p.product_name", "quantity", "sum(b.quantity)"), "p.id");

    static final SortColumns LOCATION_SORT = new SortColumns(
            Map.of(
                    "locationCode", "l.location_code",
                    "locationName", "l.location_name",
                    "quantity", "sum(b.quantity)"),
            "l.id");

    static final SortColumns WAREHOUSE_SORT = new SortColumns(
            Map.of(
                    "warehouseCode", "w.warehouse_code",
                    "warehouseName", "w.warehouse_name",
                    "quantity", "coalesce(sum(b.quantity), 0)"),
            "w.id");

    private static final String TRANSACTION_COLUMNS = """
            SELECT t.id, t.transaction_no, t.transaction_type, t.business_date, t.status, t.reason_code, t.reason,
                   t.reference_no, t.counterparty_partner_id, cp.partner_name AS cp_name, t.source_type, t.source_id,
                   t.related_transaction_id, t.approved_by, au.name AS approved_by_name, t.approved_at, t.note,
                   t.created_by, cu.name AS created_by_name, t.created_at, t.request_id,
                   (SELECT count(*) FROM inventory.ledger_entries x WHERE x.transaction_id = t.id) AS line_count,
                   (SELECT coalesce(sum(x.quantity_delta), 0) FROM inventory.ledger_entries x
                    WHERE x.transaction_id = t.id AND x.quantity_delta > 0) AS increase,
                   (SELECT coalesce(-sum(x.quantity_delta), 0) FROM inventory.ledger_entries x
                    WHERE x.transaction_id = t.id AND x.quantity_delta < 0) AS decrease,
                   CASE t.source_type
                       WHEN 'STOCK_TRANSACTION' THEN (SELECT s.transaction_no FROM inventory.stock_transactions s
                                                      WHERE s.id = t.source_id)
                       WHEN 'STOCK_COUNT' THEN (SELECT c.count_no FROM inventory.stock_counts c WHERE c.id = t.source_id)
                   END AS source_label
            """;

    /** 정정 때 생긴 취소 묶음의 중복 요청 키 끝. 앞부분이 다시 기록한 묶음의 키다({@code ReversalService#correct}). */
    private static final String CORRECTION_REVERSAL_SUFFIX = ":reversal";

    private static final String TRANSACTION_FROM = """
            FROM inventory.stock_transactions t
            LEFT JOIN partner.partners cp ON cp.id = t.counterparty_partner_id
            LEFT JOIN auth.users au ON au.id = t.approved_by
            LEFT JOIN auth.users cu ON cu.id = t.created_by
            WHERE TRUE
            """;

    static final SortColumns TRANSACTION_SORT = new SortColumns(
            Map.of(
                    "businessDate", "t.business_date",
                    "transactionNo", "t.transaction_no",
                    "createdAt", "t.created_at"),
            "t.id");

    private static final String LINE_COLUMNS = """
            SELECT e.id, e.transaction_id, e.line_no, e.product_id, p.item_code, p.product_name, p.unit, e.location_id,
                   l.location_code, l.location_name, l.location_type, e.stock_condition, e.owner_type,
                   e.owner_partner_id, op.partner_name AS op_name, e.quantity_delta, e.equipment_id, e.pair_id,
                   e.trade_line_id, e.reversal_of_entry_id, e.item_code_snapshot, e.product_name_snapshot, e.note
            """;

    private static final String LINE_FROM = """
            FROM inventory.ledger_entries e
            JOIN product.products p ON p.id = e.product_id
            JOIN warehouse.locations l ON l.id = e.location_id
            LEFT JOIN partner.partners op ON op.id = e.owner_partner_id
            """;

    /** 처리 줄 목록에서 정렬할 수 있는 항목. 같은 값이면 처리 묶음, 줄 번호 순서. */
    static final SortColumns LINE_SORT = new SortColumns(
            Map.of(
                    "businessDate", "e.business_date",
                    "transactionNo", "t.transaction_no",
                    "itemCode", "p.item_code",
                    "createdAt", "t.created_at"),
            "e.transaction_id, e.line_no");

    private final JdbcClient jdbc;

    JdbcInventoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public CutoverView findCutover() {
        return jdbc.sql("""
                        SELECT c.cutover_date, c.set_by, u.name AS set_by_name, c.set_at, c.version
                        FROM inventory.cutover c
                        LEFT JOIN auth.users u ON u.id = c.set_by
                        WHERE c.id = 1
                        """)
                .query((rs, n) -> new CutoverView(
                        rs.getObject("cutover_date", LocalDate.class),
                        false,
                        user(rs, "set_by", "set_by_name"),
                        seoul(rs.getObject("set_at", OffsetDateTime.class)),
                        rs.getInt("version")))
                .single();
    }

    @Override
    public Page<StockBalanceView> findStock(StockFilter filter, StockGrouping grouping, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        stockConditions(filter, conditions, params);
        String where = and(conditions);
        return switch (grouping) {
            case NONE -> stockRows(filter, where, params, pageable);
            case PRODUCT -> stockByProduct(filter, where, params, pageable);
            case LOCATION -> stockByLocation(filter, where, params, pageable);
        };
    }

    private Page<StockBalanceView> stockRows(
            StockFilter filter, String where, Map<String, Object> params, Pageable pageable) {
        String zero = filter.includeZero() ? "" : "AND b.quantity > 0\n";
        long total = jdbc.sql("SELECT count(*) " + STOCK_FROM + where + zero)
                .params(params)
                .query(Long.class)
                .single();
        List<StockBalanceView> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT b.product_id, p.item_code, p.product_name, p.unit, b.location_id, l.location_code, l.location_name,
                                       l.location_type, w.id AS w_id, w.warehouse_code, w.warehouse_name, b.stock_condition,
                                       b.owner_type, b.owner_partner_id, op.partner_name AS op_name, b.quantity
                                """ + STOCK_FROM + where + zero
                                + STOCK_SORT.orderBy(sortOr(pageable, "itemCode", "locationCode"))
                                + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> new StockBalanceView(
                                product(rs),
                                location(rs),
                                warehouse(rs),
                                StockCondition.valueOf(rs.getString("stock_condition")),
                                OwnerType.valueOf(rs.getString("owner_type")),
                                partner(rs, "owner_partner_id", "op_name"),
                                rs.getLong("quantity"),
                                null,
                                null,
                                null))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    private Page<StockBalanceView> stockByProduct(
            StockFilter filter, String where, Map<String, Object> params, Pageable pageable) {
        String group = "GROUP BY p.id, p.item_code, p.product_name\n"
                + (filter.includeZero() ? "" : "HAVING sum(b.quantity) > 0\n");
        long total = jdbc.sql("SELECT count(*) FROM (SELECT p.id " + STOCK_FROM + where + group + ") g")
                .params(params)
                .query(Long.class)
                .single();
        List<StockBalanceView> items = total == 0
                ? List.of()
                : jdbc.sql(
                                "SELECT p.id AS product_id, p.item_code, p.product_name, p.unit, sum(b.quantity) AS quantity,\n"
                                        + CONDITION_SUMS + STOCK_FROM + where + group
                                        + PRODUCT_SORT.orderBy(sortOr(pageable, "itemCode"))
                                        + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> {
                            Map<StockCondition, Long> byCondition = conditionQuantities(rs);
                            long allocated = 0; // 배정 수량은 StockQueryService가 allocation에 물어 붙인다
                            return new StockBalanceView(
                                    product(rs),
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    rs.getLong("quantity"),
                                    byCondition,
                                    allocated,
                                    Math.max(0, byCondition.get(StockCondition.AVAILABLE) - allocated));
                        })
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    private Page<StockBalanceView> stockByLocation(
            StockFilter filter, String where, Map<String, Object> params, Pageable pageable) {
        String group = """
                GROUP BY l.id, l.location_code, l.location_name, l.location_type, w.id, w.warehouse_code, w.warehouse_name
                """ + (filter.includeZero() ? "" : "HAVING sum(b.quantity) > 0\n");
        long total = jdbc.sql("SELECT count(*) FROM (SELECT l.id " + STOCK_FROM + where + group + ") g")
                .params(params)
                .query(Long.class)
                .single();
        List<StockBalanceView> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT l.id AS location_id, l.location_code, l.location_name, l.location_type,
                                       w.id AS w_id, w.warehouse_code, w.warehouse_name, sum(b.quantity) AS quantity,
                                """ + CONDITION_SUMS + STOCK_FROM + where + group
                                + LOCATION_SORT.orderBy(sortOr(pageable, "locationCode"))
                                + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> new StockBalanceView(
                                null,
                                location(rs),
                                warehouse(rs),
                                null,
                                null,
                                null,
                                rs.getLong("quantity"),
                                conditionQuantities(rs),
                                null,
                                null))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Page<WarehouseStockView> findStockByWarehouse(String keyword, Pageable pageable) {
        String where = "WHERE w.deleted_at IS NULL\n";
        Map<String, Object> params = new HashMap<>();
        if (keyword != null) {
            where +=
                    "AND (w.warehouse_code ILIKE :pattern ESCAPE '\\' OR w.warehouse_name ILIKE :pattern ESCAPE '\\')\n";
            params.put("pattern", "%" + escapeLike(keyword) + "%");
        }
        long total = jdbc.sql("SELECT count(*) FROM warehouse.warehouses w " + where)
                .params(params)
                .query(Long.class)
                .single();
        List<WarehouseStockView> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT w.id AS w_id, w.warehouse_code, w.warehouse_name, w.address, w.is_active,
                                       coalesce(sum(b.quantity), 0) AS quantity,
                                """ + CONDITION_SUMS + """
                                FROM warehouse.warehouses w
                                LEFT JOIN warehouse.locations l ON l.warehouse_id = w.id
                                LEFT JOIN inventory.stock_balances b ON b.location_id = l.id
                                """ + where + "GROUP BY w.id\n"
                                + WAREHOUSE_SORT.orderBy(sortOr(pageable, "warehouseCode"))
                                + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> new WarehouseStockView(
                                warehouse(rs),
                                rs.getString("address"),
                                rs.getBoolean("is_active"),
                                rs.getLong("quantity"),
                                conditionQuantities(rs)))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    private static void stockConditions(StockFilter filter, List<String> conditions, Map<String, Object> params) {
        if (filter.productId() != null) {
            conditions.add("b.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.categoryId() != null) {
            conditions.add("p.category_id = :categoryId");
            params.put("categoryId", filter.categoryId());
        }
        if (filter.internalOnly()) {
            conditions.add("l.location_type = 'INTERNAL'");
        }
        if (filter.warehouseId() != null) {
            conditions.add("l.warehouse_id = :warehouseId");
            params.put("warehouseId", filter.warehouseId());
        }
        if (filter.locationId() != null) {
            conditions.add("b.location_id = :locationId");
            params.put("locationId", filter.locationId());
        }
        if (!filter.conditions().isEmpty()) {
            conditions.add("b.stock_condition IN (:conditions)");
            params.put(
                    "conditions",
                    filter.conditions().stream().map(StockCondition::name).toList());
        }
        if (filter.ownerType() != null) {
            conditions.add("b.owner_type = :ownerType");
            params.put("ownerType", filter.ownerType().name());
        }
        if (filter.ownerPartnerId() != null) {
            conditions.add("b.owner_partner_id = :ownerPartnerId");
            params.put("ownerPartnerId", filter.ownerPartnerId());
        }
        if (filter.keyword() != null) {
            conditions.add("(p.item_code ILIKE :pattern ESCAPE '\\' OR p.product_name ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
        }
    }

    @Override
    public Page<StockTransactionView> findTransactions(TransactionFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (!filter.types().isEmpty()) {
            conditions.add("t.transaction_type IN (:types)");
            params.put(
                    "types", filter.types().stream().map(TransactionType::name).toList());
        }
        if (filter.businessDateFrom() != null) {
            conditions.add("t.business_date >= :from");
            params.put("from", filter.businessDateFrom());
        }
        if (filter.businessDateTo() != null) {
            conditions.add("t.business_date <= :to");
            params.put("to", filter.businessDateTo());
        }
        List<String> lineConditions = new ArrayList<>();
        if (filter.productId() != null) {
            lineConditions.add("e.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.locationId() != null) {
            lineConditions.add("e.location_id = :locationId");
            params.put("locationId", filter.locationId());
        }
        if (filter.equipmentId() != null) {
            lineConditions.add("e.equipment_id = :equipmentId");
            params.put("equipmentId", filter.equipmentId());
        }
        if (!lineConditions.isEmpty()) {
            conditions.add("EXISTS (SELECT 1 FROM inventory.ledger_entries e WHERE e.transaction_id = t.id AND "
                    + String.join(" AND ", lineConditions) + ")");
        }
        if (filter.createdBy() != null) {
            conditions.add("t.created_by = :createdBy");
            params.put("createdBy", filter.createdBy());
        }
        if (filter.sourceId() != null) {
            conditions.add("t.source_id = :sourceId");
            params.put("sourceId", filter.sourceId());
        }
        if (filter.transactionNo() != null) {
            conditions.add("t.transaction_no ILIKE :transactionNo ESCAPE '\\'");
            params.put("transactionNo", "%" + escapeLike(filter.transactionNo()) + "%");
            params.put("exact", filter.transactionNo());
        }
        String exact = filter.transactionNo() == null ? null : "lower(t.transaction_no) = lower(:exact)";
        String where = and(conditions);
        long total = jdbc.sql("SELECT count(*) " + TRANSACTION_FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<StockTransactionView> items = jdbc.sql(TRANSACTION_COLUMNS + TRANSACTION_FROM + where
                        + TRANSACTION_SORT.orderBy(sameDayByCreatedAt(sortOr(pageable, "businessDate")), exact)
                        + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, n) -> transaction(rs, null, List.of()))
                .list();
        List<UUID> ids = items.stream().map(StockTransactionView::id).toList();
        Map<UUID, List<ReversedBy>> reversed = reversedBy(ids);
        Map<UUID, CorrectedBy> corrected = correctedBy(ids);
        items = items.stream()
                .map(t -> t.withReversed(reversed.getOrDefault(t.id(), List.of()), corrected.get(t.id())))
                .toList();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<StockTransactionView> findTransaction(UUID id) {
        record Found(StockTransactionView transaction, String requestId) {}
        return jdbc.sql(TRANSACTION_COLUMNS + TRANSACTION_FROM + "AND t.id = :id")
                .param("id", id)
                .query((rs, n) -> new Found(transaction(rs, List.of(), List.of()), rs.getString("request_id")))
                .optional()
                .map(found -> {
                    StockTransactionView t = found.transaction();
                    CorrectedBy corrected = t.transactionType() == TransactionType.REVERSAL
                            ? correctionWith(t.relatedTransactionId(), found.requestId())
                            : correctedBy(List.of(id)).get(id);
                    return t.withReversed(reversedBy(List.of(id)).getOrDefault(id, List.of()), corrected);
                });
    }

    @Override
    public Page<StockTransactionLineView> findTransactionLines(TransactionFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (!filter.types().isEmpty()) {
            conditions.add("t.transaction_type IN (:types)");
            params.put("types", filter.types().stream().map(Enum::name).toList());
        }
        if (filter.businessDateFrom() != null) {
            conditions.add("e.business_date >= :from");
            params.put("from", filter.businessDateFrom());
        }
        if (filter.businessDateTo() != null) {
            conditions.add("e.business_date <= :to");
            params.put("to", filter.businessDateTo());
        }
        if (filter.productId() != null) {
            conditions.add("e.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.locationId() != null) {
            conditions.add("e.location_id = :locationId");
            params.put("locationId", filter.locationId());
        }
        if (filter.equipmentId() != null) {
            conditions.add("e.equipment_id = :equipmentId");
            params.put("equipmentId", filter.equipmentId());
        }
        if (filter.createdBy() != null) {
            conditions.add("t.created_by = :createdBy");
            params.put("createdBy", filter.createdBy());
        }
        if (filter.sourceId() != null) {
            conditions.add("t.source_id = :sourceId");
            params.put("sourceId", filter.sourceId());
        }
        if (filter.transactionNo() != null) {
            conditions.add("t.transaction_no ILIKE :transactionNo ESCAPE '\\'");
            params.put("transactionNo", "%" + escapeLike(filter.transactionNo()) + "%");
            params.put("exact", filter.transactionNo());
        }
        String exact = filter.transactionNo() == null ? null : "lower(t.transaction_no) = lower(:exact)";
        String where = and(conditions);
        long total = jdbc.sql("""
                        SELECT count(*) FROM inventory.ledger_entries e
                        JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                        WHERE TRUE
                        """ + where).params(params).query(Long.class).single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<StockTransactionLineView> items = jdbc.sql(LINE_COLUMNS
                        + """
                        , t.transaction_no, t.transaction_type, t.business_date AS t_business_date, t.status,
                          (SELECT r.transaction_id FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id
                           ORDER BY r.id LIMIT 1) AS reversed_by,
                          (SELECT c.id FROM inventory.stock_transactions c
                           WHERE c.related_transaction_id = t.id AND c.transaction_type <> 'REVERSAL'
                           ORDER BY c.id DESC LIMIT 1) AS corrected_by
                        """
                        + LINE_FROM
                        + "JOIN inventory.stock_transactions t ON t.id = e.transaction_id\nWHERE TRUE\n"
                        + where
                        + LINE_SORT.orderBy(sameDayByCreatedAt(sortOr(pageable, "businessDate")))
                        + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, n) -> new StockTransactionLineView(
                        new TransactionRef(
                                rs.getObject("transaction_id", UUID.class),
                                rs.getString("transaction_no"),
                                TransactionType.valueOf(rs.getString("transaction_type")),
                                rs.getObject("t_business_date", LocalDate.class),
                                rs.getString("status")),
                        line(rs),
                        rs.getObject("reversed_by", UUID.class),
                        rs.getObject("corrected_by", UUID.class)))
                .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public List<LedgerLineView> findLines(UUID transactionId) {
        List<LedgerLineView> lines = jdbc.sql(
                        LINE_COLUMNS + LINE_FROM + "WHERE e.transaction_id = :id\nORDER BY e.line_no")
                .param("id", transactionId)
                .query((rs, n) -> line(rs))
                .list();
        return lines.isEmpty() ? draftLines(transactionId) : lines;
    }

    /** 승인 대기·반려 묶음의 요청 줄. 원장 줄과 같은 모양으로 주고 제품 번호·이름은 지금 값이다. */
    private List<LedgerLineView> draftLines(UUID transactionId) {
        return jdbc.sql("""
                        SELECT e.id, e.transaction_id, e.line_no, e.product_id, p.item_code, p.product_name, p.unit, e.location_id,
                               l.location_code, l.location_name, l.location_type, e.stock_condition, e.owner_type,
                               e.owner_partner_id, op.partner_name AS op_name, e.quantity_delta, e.equipment_id,
                               NULL::uuid AS pair_id, NULL::uuid AS trade_line_id, NULL::uuid AS reversal_of_entry_id,
                               p.item_code AS item_code_snapshot, p.product_name AS product_name_snapshot, NULL AS note
                        FROM inventory.draft_lines e
                        JOIN product.products p ON p.id = e.product_id
                        JOIN warehouse.locations l ON l.id = e.location_id
                        LEFT JOIN partner.partners op ON op.id = e.owner_partner_id
                        WHERE e.transaction_id = :id
                        ORDER BY e.line_no
                        """)
                .param("id", transactionId)
                .query((rs, n) -> line(rs))
                .list();
    }

    private static LedgerLineView line(ResultSet rs) throws SQLException {
        UUID equipmentId = rs.getObject("equipment_id", UUID.class);
        return new LedgerLineView(
                rs.getObject("id", UUID.class),
                rs.getInt("line_no"),
                product(rs),
                location(rs),
                StockCondition.valueOf(rs.getString("stock_condition")),
                OwnerType.valueOf(rs.getString("owner_type")),
                partner(rs, "owner_partner_id", "op_name"),
                rs.getInt("quantity_delta"),
                equipmentId == null ? null : new EquipmentRef(equipmentId, null),
                rs.getObject("pair_id", UUID.class),
                rs.getObject("trade_line_id", UUID.class),
                rs.getObject("reversal_of_entry_id", UUID.class),
                rs.getString("item_code_snapshot"),
                rs.getString("product_name_snapshot"),
                rs.getString("note"));
    }

    /** 묶음 id → 그 묶음의 줄을 취소한 처리. */
    private Map<UUID, List<ReversedBy>> reversedBy(List<UUID> transactionIds) {
        Map<UUID, List<ReversedBy>> result = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT o.transaction_id AS original_id, r.transaction_id AS reversing_id, o.line_no
                        FROM inventory.ledger_entries o
                        JOIN inventory.ledger_entries r ON r.reversal_of_entry_id = o.id
                        WHERE o.transaction_id IN (:ids)
                        ORDER BY o.line_no
                        """)
                .param("ids", transactionIds)
                .query((rs, n) -> {
                    result.computeIfAbsent(rs.getObject("original_id", UUID.class), k -> new ArrayList<>())
                            .add(new ReversedBy(rs.getObject("reversing_id", UUID.class), rs.getInt("line_no")));
                    return null;
                })
                .list();
        return result;
    }

    /**
     * 묶음 id → 그 묶음을 정정해 다시 기록한 처리. 원래 묶음을 가리키는 묶음은 취소 묶음(REVERSAL)과 정정으로 다시 기록한 묶음뿐이다({@code
     * StockTransaction#correctionOf}).
     */
    private Map<UUID, CorrectedBy> correctedBy(List<UUID> transactionIds) {
        Map<UUID, CorrectedBy> result = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT c.related_transaction_id, c.id, c.transaction_no
                        FROM inventory.stock_transactions c
                        WHERE c.related_transaction_id IN (:ids) AND c.transaction_type <> 'REVERSAL'
                        ORDER BY c.id
                        """)
                .param("ids", transactionIds)
                .query((rs, n) -> {
                    result.put(
                            rs.getObject("related_transaction_id", UUID.class),
                            new CorrectedBy(rs.getObject("id", UUID.class), rs.getString("transaction_no")));
                    return null;
                })
                .list();
        return result;
    }

    /** 취소 묶음이 정정 때 생긴 것이면 같은 요청으로 다시 기록한 처리. 그냥 취소한 묶음이면 null. */
    private CorrectedBy correctionWith(UUID originalId, String reversalRequestId) {
        if (originalId == null || !reversalRequestId.endsWith(CORRECTION_REVERSAL_SUFFIX)) {
            return null;
        }
        String requestId =
                reversalRequestId.substring(0, reversalRequestId.length() - CORRECTION_REVERSAL_SUFFIX.length());
        return jdbc.sql("""
                        SELECT c.id, c.transaction_no
                        FROM inventory.stock_transactions c
                        WHERE c.request_id = :requestId AND c.related_transaction_id = :originalId
                          AND c.transaction_type <> 'REVERSAL'
                        """)
                .param("requestId", requestId)
                .param("originalId", originalId)
                .query((rs, n) -> new CorrectedBy(rs.getObject("id", UUID.class), rs.getString("transaction_no")))
                .optional()
                .orElse(null);
    }

    private static StockTransactionView transaction(ResultSet rs, List<LedgerLineView> lines, List<ReversedBy> reversed)
            throws SQLException {
        String sourceType = rs.getString("source_type");
        return new StockTransactionView(
                rs.getObject("id", UUID.class),
                rs.getString("transaction_no"),
                TransactionType.valueOf(rs.getString("transaction_type")),
                rs.getObject("business_date", LocalDate.class),
                rs.getString("status"),
                rs.getString("reason_code"),
                rs.getString("reason"),
                rs.getString("reference_no"),
                partner(rs, "counterparty_partner_id", "cp_name"),
                sourceType == null
                        ? null
                        : new TransactionSourceRef(
                                sourceType, rs.getObject("source_id", UUID.class), rs.getString("source_label")),
                rs.getObject("related_transaction_id", UUID.class),
                user(rs, "approved_by", "approved_by_name"),
                seoul(rs.getObject("approved_at", OffsetDateTime.class)),
                rs.getString("note"),
                user(rs, "created_by", "created_by_name"),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                new TransactionQuantity(rs.getInt("line_count"), rs.getInt("increase"), rs.getInt("decrease")),
                lines,
                reversed,
                null,
                null,
                null);
    }

    /** 정렬을 주지 않았으면 기본 정렬. */
    private static Sort sortOr(Pageable pageable, String... defaults) {
        return pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(defaults);
    }

    /** 업무 날짜로 정렬하면 같은 날 안은 처리한 때를 같은 방향으로 본다. 최신순이면 방금 한 처리가 맨 위에 온다. */
    private static Sort sameDayByCreatedAt(Sort sort) {
        Sort.Order date = sort.getOrderFor("businessDate");
        if (date == null || sort.getOrderFor("createdAt") != null) {
            return sort;
        }
        return sort.and(Sort.by(date.getDirection(), "createdAt"));
    }

    private static Map<StockCondition, Long> conditionQuantities(ResultSet rs) throws SQLException {
        Map<StockCondition, Long> result = new EnumMap<>(StockCondition.class);
        result.put(StockCondition.AVAILABLE, rs.getLong("q_available"));
        result.put(StockCondition.INSPECTION, rs.getLong("q_inspection"));
        result.put(StockCondition.DEFECTIVE, rs.getLong("q_defective"));
        result.put(StockCondition.IN_REPAIR, rs.getLong("q_in_repair"));
        return result;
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

    private static WarehouseRef warehouse(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("w_id", UUID.class);
        return id == null ? null : new WarehouseRef(id, rs.getString("warehouse_code"), rs.getString("warehouse_name"));
    }

    private static PartnerRef partner(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new PartnerRef(id, rs.getString(nameColumn));
    }

    private static UserRef user(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new UserRef(id, rs.getString(nameColumn));
    }

    private static String and(List<String> conditions) {
        return conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
