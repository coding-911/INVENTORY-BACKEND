package kr.co.unipoint.asset.allocation.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.application.AllocationFilter;
import kr.co.unipoint.asset.allocation.application.AllocationQueries;
import kr.co.unipoint.asset.allocation.application.AllocationSummary;
import kr.co.unipoint.asset.allocation.application.AllocationView;
import kr.co.unipoint.asset.allocation.application.AvailableView;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationRef;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationTargetRef;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationTransactionRef;
import kr.co.unipoint.asset.allocation.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.allocation.application.Refs.LoanDocumentRef;
import kr.co.unipoint.asset.allocation.application.Refs.LocationRef;
import kr.co.unipoint.asset.allocation.application.Refs.PartnerRef;
import kr.co.unipoint.asset.allocation.application.Refs.ProductRef;
import kr.co.unipoint.asset.allocation.application.Refs.ProjectRef;
import kr.co.unipoint.asset.allocation.application.Refs.TradeLineRef;
import kr.co.unipoint.asset.allocation.application.Refs.UserRef;
import kr.co.unipoint.asset.allocation.domain.AllocationAction;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationStatus;
import kr.co.unipoint.asset.allocation.domain.AllocationTarget;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ProductAllocation;
import kr.co.unipoint.asset.inventory.api.StockAllocations.TransactionAllocation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 배정 화면의 {@code allocation.allocations}·{@code allocation_events} 읽기 (테이블 정의서 5.7). 표시용으로 아래 모듈의 제품·프로젝트·거래처·장비·위치·
 * 사람과 자사 창고 정상 재고를 JOIN한다(모듈 의존 규칙 7). 프로젝트·제품·장비 조건은 {@code ix_allocations_*}로 찾는다.
 */
@Component
class JdbcAllocationQueries implements AllocationQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String COLUMNS = """
            SELECT a.id, a.target_type, a.project_id, pj.project_code, pj.project_name, a.loan_document_id,
                   a.product_id, p.item_code, p.product_name, p.unit, a.source_type, a.owner_type, a.owner_partner_id,
                   op.partner_name AS op_name, a.equipment_id, e.serial_no, a.quantity, a.consumed_quantity, a.status,
                   a.note, a.created_by, cu.name AS created_by_name, a.created_at, a.updated_at, a.version,
                   a.source_trade_line_id, tl.line_no, tl.document_id, td.document_no, td.trade_type,
                   td.partner_id AS tp_id, tp.partner_name AS tp_name,
                   (SELECT ev.action FROM allocation.allocation_events ev WHERE ev.allocation_id = a.id
                    ORDER BY ev.acted_at DESC, ev.id DESC LIMIT 1) AS last_action
            """;

    private static final String FROM = """
            FROM allocation.allocations a
            JOIN product.products p ON p.id = a.product_id
            LEFT JOIN project.projects pj ON pj.id = a.project_id
            LEFT JOIN partner.partners op ON op.id = a.owner_partner_id
            LEFT JOIN equipment.equipment e ON e.id = a.equipment_id
            LEFT JOIN auth.users cu ON cu.id = a.created_by
            LEFT JOIN project.trade_lines tl ON tl.id = a.source_trade_line_id
            LEFT JOIN project.trade_documents td ON td.id = tl.document_id
            LEFT JOIN partner.partners tp ON tp.id = td.partner_id
            """;

    /** 배정 목록에서 정렬할 수 있는 항목 (API 목록 "배정 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "createdAt", "a.created_at",
                    "itemCode", "p.item_code",
                    "projectCode", "pj.project_code"),
            "a.id");

    private final JdbcClient jdbc;

    JdbcAllocationQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<AllocationView> findPage(AllocationFilter filter, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        List<String> conditions = conditions(filter, params);
        conditions.add("a.status IN (:status)");
        params.put("status", filter.status().stream().map(Enum::name).toList());
        String where = "WHERE " + String.join(" AND ", conditions) + "\n";
        long total = jdbc.sql("SELECT count(*) " + FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        List<AllocationView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + where + SORT.orderBy(pageable.getSort()) + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcAllocationQueries::allocation)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public AllocationSummary summary(AllocationFilter filter) {
        Map<String, Object> params = new HashMap<>();
        List<String> conditions = conditions(filter, params);
        conditions.add("a.status = 'ACTIVE'");
        return jdbc.sql("""
                        SELECT coalesce(sum(a.quantity - a.consumed_quantity) FILTER (WHERE a.source_type = 'STOCK'), 0) AS stock,
                               coalesce(sum(a.quantity - a.consumed_quantity) FILTER (WHERE a.source_type = 'RECEIVED'), 0) AS received,
                               coalesce(sum(a.quantity - a.consumed_quantity) FILTER (WHERE a.source_type = 'PLANNED'), 0) AS planned
                        FROM allocation.allocations a
                        """ + "WHERE " + String.join(" AND ", conditions))
                .params(params)
                .query((rs, n) ->
                        new AllocationSummary(rs.getLong("stock"), rs.getLong("received"), rs.getLong("planned")))
                .single();
    }

    /** 상태를 뺀 목록 조건. */
    private static List<String> conditions(AllocationFilter filter, Map<String, Object> params) {
        List<String> conditions = new ArrayList<>();
        if (filter.projectId() != null) {
            conditions.add("a.project_id = :projectId");
            params.put("projectId", filter.projectId());
        }
        if (filter.loanDocumentId() != null) {
            conditions.add("a.loan_document_id = :loanDocumentId");
            params.put("loanDocumentId", filter.loanDocumentId());
        }
        if (filter.productId() != null) {
            conditions.add("a.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.sourceType() != null) {
            conditions.add("a.source_type = :sourceType");
            params.put("sourceType", filter.sourceType().name());
        }
        if (filter.equipmentId() != null) {
            conditions.add("a.equipment_id = :equipmentId");
            params.put("equipmentId", filter.equipmentId());
        }
        return conditions;
    }

    @Override
    public boolean anyActiveByLine(Collection<UUID> tradeLineIds) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM allocation.allocations
                                       WHERE source_trade_line_id IN (:ids) AND status = 'ACTIVE')
                        """).param("ids", tradeLineIds).query(Boolean.class).single();
    }

    @Override
    public Map<UUID, Integer> plannedByLine(Collection<UUID> tradeLineIds) {
        Map<UUID, Integer> result = new HashMap<>();
        jdbc.sql("""
                        SELECT source_trade_line_id, sum(quantity - consumed_quantity) AS planned
                        FROM allocation.allocations
                        WHERE source_trade_line_id IN (:ids) AND status = 'ACTIVE' AND source_type = 'PLANNED'
                        GROUP BY source_trade_line_id
                        """)
                .param("ids", tradeLineIds)
                .query((rs, n) -> result.put(rs.getObject("source_trade_line_id", UUID.class), rs.getInt("planned")))
                .list();
        return result;
    }

    @Override
    public boolean anyActiveInProject(UUID projectId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM allocation.allocations
                                       WHERE project_id = :projectId AND status = 'ACTIVE')
                        """).param("projectId", projectId).query(Boolean.class).single();
    }

    @Override
    public List<TransactionAllocation> allocationsOf(UUID transactionId) {
        // 전환은 두 줄(전환 전·뒤 배정)이라 출처 단계가 더 뒤인 쪽(전환 뒤)만 센다. 처리 취소로 되돌린 줄은 음수로 같은 처리를 가리켜 더하면 빠진다.
        return jdbc.sql("""
                        SELECT a.id, ev.action, a.target_type, a.project_id, pj.project_code, pj.project_name,
                               a.loan_document_id, a.source_type, ra.source_type AS from_source_type,
                               a.product_id, p.item_code, p.product_name, p.unit, sum(ev.quantity) AS quantity
                        FROM allocation.allocation_events ev
                        JOIN allocation.allocations a ON a.id = ev.allocation_id
                        JOIN product.products p ON p.id = a.product_id
                        LEFT JOIN project.projects pj ON pj.id = a.project_id
                        LEFT JOIN allocation.allocations ra ON ra.id = ev.related_allocation_id AND ev.action = 'CONVERT'
                        WHERE ev.transaction_id = :transactionId AND ev.action IN ('CONSUME', 'CONVERT', 'RELEASE')
                          AND (ev.action <> 'CONVERT' OR %1$s > %2$s)
                        GROUP BY a.id, ev.action, a.target_type, a.project_id, pj.project_code, pj.project_name,
                                 a.loan_document_id, a.source_type, ra.source_type, a.product_id, p.item_code,
                                 p.product_name, p.unit
                        HAVING sum(ev.quantity) <> 0
                        ORDER BY min(ev.acted_at), a.id, ev.action
                        """.formatted(STAGE.formatted("a"), STAGE.formatted("ra")))
                .param("transactionId", transactionId)
                .query((rs, n) -> new TransactionAllocation(
                        rs.getObject("id", UUID.class),
                        rs.getString("action"),
                        rs.getString("target_type"),
                        rs.getObject("project_id", UUID.class),
                        rs.getString("project_code"),
                        rs.getString("project_name"),
                        rs.getObject("loan_document_id", UUID.class),
                        null,
                        rs.getString("source_type"),
                        rs.getString("from_source_type"),
                        rs.getObject("product_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("product_name"),
                        rs.getString("unit"),
                        rs.getInt("quantity")))
                .list();
    }

    /** 배정 출처의 단계. 전환은 예정 → 검수 대기 → 보유 방향으로만 한다. */
    private static final String STAGE = "CASE %1$s.source_type WHEN 'PLANNED' THEN 0 WHEN 'RECEIVED' THEN 1 ELSE 2 END";

    @Override
    public Optional<AllocationView> find(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "WHERE a.id = :id")
                .param("id", id)
                .query(JdbcAllocationQueries::allocation)
                .optional();
    }

    @Override
    public List<AllocationView.Event> findEvents(UUID allocationId) {
        return jdbc.sql("""
                        SELECT ev.action, ev.quantity, ev.reason, ev.acted_by, u.name AS acted_by_name, ev.acted_at,
                               ev.related_allocation_id, ra.target_type, ra.source_type, ra.project_id, rp.project_code, rp.project_name,
                               ra.loan_document_id, ev.transaction_id, st.transaction_no, st.transaction_type
                        FROM allocation.allocation_events ev
                        LEFT JOIN auth.users u ON u.id = ev.acted_by
                        LEFT JOIN inventory.stock_transactions st ON st.id = ev.transaction_id
                        LEFT JOIN allocation.allocations ra ON ra.id = ev.related_allocation_id
                        LEFT JOIN project.projects rp ON rp.id = ra.project_id
                        WHERE ev.allocation_id = :id
                        ORDER BY ev.acted_at, ev.id
                        """)
                .param("id", allocationId)
                .query((rs, n) -> {
                    UUID related = rs.getObject("related_allocation_id", UUID.class);
                    UUID transaction = rs.getObject("transaction_id", UUID.class);
                    return new AllocationView.Event(
                            AllocationAction.valueOf(rs.getString("action")),
                            rs.getInt("quantity"),
                            rs.getString("reason"),
                            user(rs, "acted_by", "acted_by_name"),
                            seoul(rs.getObject("acted_at", OffsetDateTime.class)),
                            related == null
                                    ? null
                                    : new AllocationRef(
                                            related, target(rs), AllocationSource.valueOf(rs.getString("source_type"))),
                            transaction == null
                                    ? null
                                    : new AllocationTransactionRef(
                                            transaction,
                                            rs.getString("transaction_no"),
                                            rs.getString("transaction_type")));
                })
                .list();
    }

    /** {@link #findAvailable}와 같이 자사 창고 정상 재고와 활성 보유 배정을 소유마다 맞춘 뒤 제품마다 더한다. */
    @Override
    public Map<UUID, ProductAllocation> allocationByProduct(Collection<UUID> productIds) {
        Map<UUID, ProductAllocation> result = new HashMap<>();
        jdbc.sql("""
                        SELECT o.product_id, sum(o.allocated) AS allocated,
                               sum(greatest(o.stock - o.allocated, 0)) AS allocatable
                        FROM (SELECT t.product_id, sum(t.stock) AS stock, sum(t.allocated) AS allocated
                              FROM (SELECT b.product_id, b.owner_type, b.owner_partner_id, b.quantity AS stock, 0 AS allocated
                                    FROM inventory.stock_balances b
                                    JOIN warehouse.locations l ON l.id = b.location_id AND l.location_type = 'INTERNAL'
                                    WHERE b.product_id IN (:ids) AND b.stock_condition = 'AVAILABLE'
                                    UNION ALL
                                    SELECT a.product_id, a.owner_type, a.owner_partner_id, 0, a.quantity - a.consumed_quantity
                                    FROM allocation.allocations a
                                    WHERE a.product_id IN (:ids) AND a.status = 'ACTIVE' AND a.source_type = 'STOCK') t
                              GROUP BY t.product_id, t.owner_type, t.owner_partner_id) o
                        GROUP BY o.product_id
                        """)
                .param("ids", productIds)
                .query((rs, n) -> result.put(
                        rs.getObject("product_id", UUID.class),
                        new ProductAllocation(rs.getLong("allocated"), rs.getLong("allocatable"))))
                .list();
        return result;
    }

    /** 자사 창고 정상 재고와 활성 보유 배정을 소유마다 맞춘다. 장비는 정상(IN_STOCK)·자사 창고·활성 배정 없음. */
    @Override
    public AvailableView findAvailable(UUID productId, OwnerType ownerType, UUID ownerPartnerId) {
        Map<String, Object> params = new HashMap<>();
        params.put("productId", productId);
        String ownerOf = ownerConditions("t", ownerType, ownerPartnerId, params);
        List<AvailableView.Owner> owners = jdbc.sql("""
                        SELECT t.owner_type, t.owner_partner_id, op.partner_name AS op_name,
                               sum(t.stock) AS stock_qty, sum(t.allocated) AS allocated_qty
                        FROM (SELECT b.owner_type, b.owner_partner_id, b.quantity AS stock, 0 AS allocated
                              FROM inventory.stock_balances b
                              JOIN warehouse.locations l ON l.id = b.location_id AND l.location_type = 'INTERNAL'
                              WHERE b.product_id = :productId AND b.stock_condition = 'AVAILABLE'
                              UNION ALL
                              SELECT a.owner_type, a.owner_partner_id, 0, a.quantity - a.consumed_quantity
                              FROM allocation.allocations a
                              WHERE a.product_id = :productId AND a.status = 'ACTIVE' AND a.source_type = 'STOCK') t
                        LEFT JOIN partner.partners op ON op.id = t.owner_partner_id
                        WHERE TRUE
                        """ + ownerOf + """
                        GROUP BY t.owner_type, t.owner_partner_id, op.partner_name
                        HAVING sum(t.stock) > 0 OR sum(t.allocated) > 0
                        ORDER BY t.owner_type, op.partner_name NULLS FIRST
                        """)
                .params(params)
                .query((rs, n) -> {
                    long stock = rs.getLong("stock_qty");
                    long allocated = rs.getLong("allocated_qty");
                    return new AvailableView.Owner(
                            OwnerType.valueOf(rs.getString("owner_type")),
                            partner(rs, "owner_partner_id", "op_name"),
                            stock,
                            allocated,
                            Math.max(0, stock - allocated));
                })
                .list();
        long available = owners.stream()
                .mapToLong(AvailableView.Owner::availableQuantity)
                .sum();
        return new AvailableView(productId, available, owners, plannedCandidates(productId));
    }

    @Override
    public Page<AvailableView.Equipment> findAvailableEquipment(
            UUID productId, OwnerType ownerType, UUID ownerPartnerId, String serialNo, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        params.put("productId", productId);
        String where = """
                FROM equipment.equipment e
                JOIN warehouse.locations l ON l.id = e.current_location_id AND l.location_type = 'INTERNAL'
                LEFT JOIN partner.partners op ON op.id = e.owner_partner_id
                WHERE e.product_id = :productId AND e.status = 'IN_STOCK'
                  AND NOT EXISTS (SELECT 1 FROM allocation.allocations a
                                  WHERE a.equipment_id = e.id AND a.status = 'ACTIVE')
                """ + ownerConditions("e", ownerType, ownerPartnerId, params);
        if (serialNo != null) {
            where += " AND e.serial_no ILIKE :serialNo\n";
            params.put("serialNo", "%" + likeEscape(serialNo) + "%");
        }
        long total = jdbc.sql("SELECT count(*) " + where)
                .params(params)
                .query(Long.class)
                .single();
        List<AvailableView.Equipment> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT e.id, e.serial_no, e.owner_type, e.owner_partner_id, op.partner_name AS op_name,
                                       l.id AS l_id, l.location_code, l.location_name, l.location_type
                                """ + where + """
                                ORDER BY l.location_code, e.serial_no NULLS LAST, e.id
                                LIMIT :limit OFFSET :offset
                                """)
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> new AvailableView.Equipment(
                                new EquipmentRef(rs.getObject("id", UUID.class), rs.getString("serial_no")),
                                OwnerType.valueOf(rs.getString("owner_type")),
                                partner(rs, "owner_partner_id", "op_name"),
                                new LocationRef(
                                        rs.getObject("l_id", UUID.class),
                                        rs.getString("location_code"),
                                        rs.getString("location_name"),
                                        rs.getString("location_type"))))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String likeEscape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 확정 매입·선발주 문서의 창고 경유·마감 전·잔량 있는 품목과 그 품목의 활성 예정 배정. 품목은 {@code ix_trade_lines_product_id}로 찾는다. */
    private List<AvailableView.PlannedCandidate> plannedCandidates(UUID productId) {
        return jdbc.sql("""
                        SELECT tl.id AS source_trade_line_id, tl.line_no, tl.document_id, td.document_no, td.trade_type,
                               td.partner_id AS tp_id, tp.partner_name AS tp_name,
                               pj.id AS project_id, pj.project_code, pj.project_name,
                               tl.quantity - tl.opening_fulfilled_quantity - tl.fulfilled_quantity - tl.closed_quantity
                                   AS remaining,
                               coalesce((SELECT sum(a.quantity - a.consumed_quantity) FROM allocation.allocations a
                                         WHERE a.source_trade_line_id = tl.id AND a.status = 'ACTIVE'
                                           AND a.source_type = 'PLANNED'), 0) AS planned
                        FROM project.trade_lines tl
                        JOIN project.trade_documents td ON td.id = tl.document_id
                        JOIN project.projects pj ON pj.id = td.project_id
                        LEFT JOIN partner.partners tp ON tp.id = td.partner_id
                        WHERE tl.product_id = :productId AND tl.deleted_at IS NULL AND tl.route = 'WAREHOUSE'
                          AND tl.closed_quantity = 0
                          AND td.deleted_at IS NULL AND td.status = 'CONFIRMED'
                          AND td.trade_type IN ('PURCHASE', 'PRE_ORDER')
                          AND tl.quantity - tl.opening_fulfilled_quantity - tl.fulfilled_quantity - tl.closed_quantity > 0
                        ORDER BY td.document_date, td.id, tl.line_no
                        """)
                .param("productId", productId)
                .query((rs, n) -> new AvailableView.PlannedCandidate(
                        tradeLine(rs),
                        new ProjectRef(
                                rs.getObject("project_id", UUID.class),
                                rs.getString("project_code"),
                                rs.getString("project_name")),
                        rs.getInt("remaining"),
                        rs.getInt("planned")))
                .list();
    }

    /** {@code source_trade_line_id}·{@code line_no}·{@code document_id}·{@code document_no}·{@code trade_type}·{@code tp_id}·{@code tp_name} 칸. */
    private static TradeLineRef tradeLine(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("source_trade_line_id", UUID.class);
        return id == null
                ? null
                : new TradeLineRef(
                        id,
                        rs.getInt("line_no"),
                        rs.getObject("document_id", UUID.class),
                        rs.getString("document_no"),
                        rs.getString("trade_type"),
                        partner(rs, "tp_id", "tp_name"));
    }

    private static String ownerConditions(
            String alias, OwnerType ownerType, UUID ownerPartnerId, Map<String, Object> params) {
        StringBuilder sql = new StringBuilder();
        if (ownerType != null) {
            sql.append("AND ").append(alias).append(".owner_type = :ownerType\n");
            params.put("ownerType", ownerType.name());
        }
        if (ownerPartnerId != null) {
            sql.append("AND ").append(alias).append(".owner_partner_id = :ownerPartnerId\n");
            params.put("ownerPartnerId", ownerPartnerId);
        }
        return sql.toString();
    }

    /**
     * {@code target_type}·{@code project_id}·{@code project_code}·{@code project_name}·{@code loan_document_id} 칸으로 배정 대상을 만든다. 대차
     * 번호는 서비스가 채운다.
     */
    private static AllocationTargetRef target(ResultSet rs) throws SQLException {
        UUID projectId = rs.getObject("project_id", UUID.class);
        UUID loanDocumentId = rs.getObject("loan_document_id", UUID.class);
        return new AllocationTargetRef(
                AllocationTarget.valueOf(rs.getString("target_type")),
                projectId == null
                        ? null
                        : new ProjectRef(projectId, rs.getString("project_code"), rs.getString("project_name")),
                loanDocumentId == null ? null : new LoanDocumentRef(loanDocumentId, null));
    }

    private static AllocationView allocation(ResultSet rs, int rowNum) throws SQLException {
        AllocationStatus status = AllocationStatus.valueOf(rs.getString("status"));
        int quantity = rs.getInt("quantity");
        int consumed = rs.getInt("consumed_quantity");
        UUID equipmentId = rs.getObject("equipment_id", UUID.class);
        return new AllocationView(
                rs.getObject("id", UUID.class),
                target(rs),
                new ProductRef(
                        rs.getObject("product_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("product_name"),
                        rs.getString("unit")),
                AllocationSource.valueOf(rs.getString("source_type")),
                tradeLine(rs),
                rs.getString("owner_type") == null ? null : OwnerType.valueOf(rs.getString("owner_type")),
                partner(rs, "owner_partner_id", "op_name"),
                equipmentId == null ? null : new EquipmentRef(equipmentId, rs.getString("serial_no")),
                quantity,
                consumed,
                status == AllocationStatus.ACTIVE ? quantity - consumed : 0,
                status,
                rs.getString("note"),
                user(rs, "created_by", "created_by_name"),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"),
                rs.getString("last_action") == null ? null : AllocationAction.valueOf(rs.getString("last_action")),
                null);
    }

    private static PartnerRef partner(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new PartnerRef(id, rs.getString(nameColumn));
    }

    private static UserRef user(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new UserRef(id, rs.getString(nameColumn));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
