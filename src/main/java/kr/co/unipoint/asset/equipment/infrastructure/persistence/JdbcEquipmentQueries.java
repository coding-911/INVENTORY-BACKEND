package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView.EquipmentTransactionRef;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView.SourceRef;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView.UserRef;
import kr.co.unipoint.asset.equipment.application.EquipmentFilter;
import kr.co.unipoint.asset.equipment.application.EquipmentQueries;
import kr.co.unipoint.asset.equipment.application.EquipmentQueries.StockedRow;
import kr.co.unipoint.asset.equipment.application.EquipmentView;
import kr.co.unipoint.asset.equipment.application.EquipmentView.LocationRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.PartnerRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProductRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProjectRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.WarrantySummary;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link EquipmentQueries}의 JdbcClient 구현. 제품·위치·거래처·프로젝트는 아래 모듈 테이블을 JOIN해 이름을 붙인다. 장비 이력의 처리 묶음은 원장 줄(PK) →
 * 처리 묶음(PK)으로, 취소 여부는 {@code ix_ledger_entries_reversal_of_entry_id}로 찾는다.
 */
@Component
class JdbcEquipmentQueries implements EquipmentQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String COLUMNS = """
            SELECT q.id, q.product_id, p.item_code, p.product_name, p.unit, q.serial_no, q.serial_status, q.status,
                   q.current_location_id, l.location_code, l.location_name, l.location_type,
                   q.owner_type, q.owner_partner_id, op.partner_name AS op_name,
                   q.project_id, pj.project_code, pj.project_name,
                   q.delivered_partner_id, dp.partner_name AS dp_name,
                   q.replaced_by_equipment_id, rb.serial_no AS rb_serial_no, rp.id AS replaces_id, q.origin_type, q.last_event_date, q.note,
                   w.status AS w_status, w.start_date AS w_start, w.end_date AS w_end, q.version
            """;

    private static final String FROM = """
            FROM equipment.equipment q
            JOIN product.products p ON p.id = q.product_id
            LEFT JOIN warehouse.locations l ON l.id = q.current_location_id
            LEFT JOIN partner.partners op ON op.id = q.owner_partner_id
            LEFT JOIN project.projects pj ON pj.id = q.project_id
            LEFT JOIN partner.partners dp ON dp.id = q.delivered_partner_id
            LEFT JOIN equipment.warranties w ON w.equipment_id = q.id
            LEFT JOIN equipment.equipment rb ON rb.id = q.replaced_by_equipment_id
            LEFT JOIN LATERAL (
                SELECT r.id FROM equipment.equipment r WHERE r.replaced_by_equipment_id = q.id ORDER BY r.id LIMIT 1
            ) rp ON TRUE
            WHERE TRUE
            """;

    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "serialNo", "q.serial_no",
                    "itemCode", "p.item_code",
                    "productName", "p.product_name",
                    "status", "q.status",
                    "lastEventDate", "q.last_event_date"),
            "q.id");

    /** 교환 요청으로 이 매입 문서에 반품했고(살아 있는 반품 줄) 아직 대체 장비가 없는 장비(EQ11). */
    private static final String AWAITING_EXCHANGE = """
            q.status = 'RETURNED_TO_SUPPLIER' AND q.replaced_by_equipment_id IS NULL
            AND EXISTS (SELECT 1 FROM inventory.ledger_entries e
                        JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                        WHERE e.equipment_id = q.id AND e.reversal_of_entry_id IS NULL
                          AND t.transaction_type = 'SUPPLIER_RETURN' AND t.reason_code = 'EXCHANGE_REQUEST'
                          AND t.source_type = 'TRADE_DOCUMENT' AND t.source_id = :exchangeDocumentId
                          AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id))""";

    private final JdbcClient jdbc;

    JdbcEquipmentQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<EquipmentView> findPage(EquipmentFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.serialNo() != null) {
            conditions.add("q.serial_no ILIKE :serialNo");
            params.put("serialNo", "%" + escapeLike(filter.serialNo()) + "%");
            params.put("exact", filter.serialNo());
        }
        if (filter.productId() != null) {
            conditions.add("q.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (!filter.statuses().isEmpty()) {
            conditions.add("q.status IN (:statuses)");
            params.put("statuses", filter.statuses().stream().map(Enum::name).toList());
        }
        if (filter.serialStatus() != null) {
            conditions.add("q.serial_status = :serialStatus");
            params.put("serialStatus", filter.serialStatus().name());
        }
        if (filter.locationId() != null) {
            conditions.add("q.current_location_id = :locationId");
            params.put("locationId", filter.locationId());
        }
        if (filter.projectId() != null) {
            conditions.add("q.project_id = :projectId");
            params.put("projectId", filter.projectId());
        }
        if (filter.deliveredPartnerId() != null) {
            conditions.add("q.delivered_partner_id = :deliveredPartnerId");
            params.put("deliveredPartnerId", filter.deliveredPartnerId());
        }
        if (filter.originType() != null) {
            conditions.add("q.origin_type = :originType");
            params.put("originType", filter.originType().name());
        }
        if (filter.exchangeDocumentId() != null) {
            conditions.add(AWAITING_EXCHANGE);
            params.put("exchangeDocumentId", filter.exchangeDocumentId());
        }
        if (!filter.loanLineIds().isEmpty()) {
            conditions.add("""
                    EXISTS (SELECT 1 FROM inventory.ledger_entries e
                            WHERE e.equipment_id = q.id AND e.loan_line_id IN (:loanLineIds)
                              AND e.quantity_delta > 0 AND e.reversal_of_entry_id IS NULL
                              AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id))""");
            params.put("loanLineIds", filter.loanLineIds());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        long total = jdbc.sql(
                        "SELECT count(*) FROM equipment.equipment q JOIN product.products p ON p.id = q.product_id "
                                + "WHERE TRUE\n" + where)
                .params(params)
                .query(Long.class)
                .single();
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by("itemCode", "serialNo");
        List<EquipmentView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + where
                                + SORT.orderBy(
                                        sort, filter.serialNo() == null ? null : "lower(q.serial_no) = lower(:exact)")
                                + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> equipment(rs))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<EquipmentView> find(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "AND q.id = :id")
                .param("id", id)
                .query((rs, n) -> equipment(rs))
                .optional();
    }

    @Override
    public List<EquipmentView> findAll(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, EquipmentView> byId = new HashMap<>();
        jdbc.sql(COLUMNS + FROM + "AND q.id IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> equipment(rs))
                .list()
                .forEach(view -> byId.put(view.id(), view));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    @Override
    public List<EquipmentEventView> findEvents(UUID equipmentId) {
        return jdbc.sql("""
                        SELECT ev.id, ev.event_type, ev.business_date, ev.from_status, ev.to_status,
                               ev.from_location_id, fl.location_code AS fl_code, fl.location_name AS fl_name,
                               fl.location_type AS fl_type, ev.to_location_id, tl.location_code AS tl_code,
                               tl.location_name AS tl_name, tl.location_type AS tl_type, ev.old_value, ev.new_value,
                               ev.source_type, ev.source_id, ev.ledger_entry_id, ev.note, ev.created_by,
                               u.name AS created_by_name, ev.created_at,
                               st.id AS transaction_id, st.transaction_no, st.transaction_type,
                               EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = le.id)
                                   AS reversed
                        FROM equipment.equipment_events ev
                        LEFT JOIN inventory.ledger_entries le ON le.id = ev.ledger_entry_id
                        LEFT JOIN inventory.stock_transactions st ON st.id = le.transaction_id
                        LEFT JOIN warehouse.locations fl ON fl.id = ev.from_location_id
                        LEFT JOIN warehouse.locations tl ON tl.id = ev.to_location_id
                        LEFT JOIN auth.users u ON u.id = ev.created_by
                        WHERE ev.equipment_id = :id
                        ORDER BY ev.business_date, ev.created_at, ev.id
                        """)
                .param("id", equipmentId)
                .query((rs, n) -> new EquipmentEventView(
                        rs.getObject("id", UUID.class),
                        rs.getString("event_type"),
                        rs.getObject("business_date", LocalDate.class),
                        status(rs.getString("from_status")),
                        status(rs.getString("to_status")),
                        location(rs, "from_location_id", "fl_code", "fl_name", "fl_type"),
                        location(rs, "to_location_id", "tl_code", "tl_name", "tl_type"),
                        rs.getString("old_value"),
                        rs.getString("new_value"),
                        rs.getString("source_type") == null
                                ? null
                                : new SourceRef(rs.getString("source_type"), rs.getObject("source_id", UUID.class)),
                        rs.getObject("ledger_entry_id", UUID.class),
                        rs.getObject("transaction_id", UUID.class) == null
                                ? null
                                : new EquipmentTransactionRef(
                                        rs.getObject("transaction_id", UUID.class),
                                        rs.getString("transaction_no"),
                                        rs.getString("transaction_type"),
                                        rs.getBoolean("reversed")),
                        rs.getString("note"),
                        new UserRef(rs.getObject("created_by", UUID.class), rs.getString("created_by_name")),
                        seoul(rs.getObject("created_at", OffsetDateTime.class))))
                .list();
    }

    @Override
    public Map<UUID, String> findSerials(Collection<UUID> ids) {
        Map<UUID, String> result = new HashMap<>();
        jdbc.sql("SELECT id, serial_no FROM equipment.equipment WHERE id IN (:ids)")
                .param("ids", ids)
                .query(rs -> {
                    result.put(rs.getObject("id", UUID.class), rs.getString("serial_no"));
                });
        return result;
    }

    @Override
    public Map<UUID, LocalDate> findLastEventDates(Collection<UUID> ids) {
        Map<UUID, LocalDate> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT ev.equipment_id, max(ev.business_date) AS last_date
                        FROM equipment.equipment_events ev
                        WHERE ev.equipment_id IN (:ids) AND ev.to_status IS NOT NULL
                          AND ev.event_type NOT IN ('REVERSAL', 'DIRECT_DELIVERY_CANCELLED')
                          AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r
                                          WHERE r.reversal_of_entry_id = ev.ledger_entry_id)
                        GROUP BY ev.equipment_id
                        """).param("ids", ids).query(rs -> {
            result.put(rs.getObject("equipment_id", UUID.class), rs.getObject("last_date", LocalDate.class));
        });
        return result;
    }

    @Override
    public Set<UUID> findAwaitingExchange(UUID purchaseDocumentId, Collection<UUID> equipmentIds) {
        if (equipmentIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("SELECT q.id FROM equipment.equipment q WHERE q.id IN (:ids) AND " + AWAITING_EXCHANGE)
                        .param("ids", equipmentIds)
                        .param("exchangeDocumentId", purchaseDocumentId)
                        .query(UUID.class)
                        .list());
    }

    @Override
    public Map<UUID, String> findLocationTypes(Collection<UUID> locationIds) {
        Map<UUID, String> result = new HashMap<>();
        if (locationIds.isEmpty()) {
            return result;
        }
        jdbc.sql("SELECT id, location_type FROM warehouse.locations WHERE id IN (:ids)")
                .param("ids", locationIds)
                .query(rs -> {
                    result.put(rs.getObject("id", UUID.class), rs.getString("location_type"));
                });
        return result;
    }

    @Override
    public List<StockedRow> findStocked(Collection<UUID> productIds, Collection<UUID> locationIds) {
        if (productIds.isEmpty() || locationIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT id, serial_no, product_id, current_location_id, status, owner_type, owner_partner_id
                        FROM equipment.equipment
                        WHERE product_id IN (:products) AND current_location_id IN (:locations)
                          AND status IN ('IN_STOCK', 'INSPECTION', 'DEFECTIVE', 'IN_REPAIR')
                        ORDER BY id
                        """)
                .param("products", productIds)
                .param("locations", locationIds)
                .query((rs, n) -> new StockedRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("serial_no"),
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("current_location_id", UUID.class),
                        EquipmentStatus.valueOf(rs.getString("status")),
                        OwnerType.valueOf(rs.getString("owner_type")),
                        rs.getObject("owner_partner_id", UUID.class)))
                .list();
    }

    @Override
    public List<StockedRow> findRows(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT id, serial_no, product_id, current_location_id, status, owner_type, owner_partner_id
                        FROM equipment.equipment
                        WHERE id IN (:ids)
                        """)
                .param("ids", ids)
                .query((rs, n) -> new StockedRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("serial_no"),
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("current_location_id", UUID.class),
                        EquipmentStatus.valueOf(rs.getString("status")),
                        OwnerType.valueOf(rs.getString("owner_type")),
                        rs.getObject("owner_partner_id", UUID.class)))
                .list();
    }

    @Override
    public List<StockedRow> findBySerial(UUID productId, Collection<String> serialNos) {
        if (serialNos.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT id, serial_no, product_id, current_location_id, status, owner_type, owner_partner_id
                        FROM equipment.equipment
                        WHERE product_id = :productId AND serial_no IN (:serials) AND status <> 'RECEIPT_CANCELLED'
                        """)
                .param("productId", productId)
                .param("serials", serialNos)
                .query((rs, n) -> new StockedRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("serial_no"),
                        rs.getObject("product_id", UUID.class),
                        rs.getObject("current_location_id", UUID.class),
                        EquipmentStatus.valueOf(rs.getString("status")),
                        OwnerType.valueOf(rs.getString("owner_type")),
                        rs.getObject("owner_partner_id", UUID.class)))
                .list();
    }

    private static EquipmentView equipment(ResultSet rs) throws SQLException {
        String warrantyStatus = rs.getString("w_status");
        UUID projectId = rs.getObject("project_id", UUID.class);
        return new EquipmentView(
                rs.getObject("id", UUID.class),
                new ProductRef(
                        rs.getObject("product_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("product_name"),
                        rs.getString("unit")),
                rs.getString("serial_no"),
                SerialStatus.valueOf(rs.getString("serial_status")),
                EquipmentStatus.valueOf(rs.getString("status")),
                location(rs, "current_location_id", "location_code", "location_name", "location_type"),
                OwnerType.valueOf(rs.getString("owner_type")),
                partner(rs, "owner_partner_id", "op_name"),
                projectId == null
                        ? null
                        : new ProjectRef(projectId, rs.getString("project_code"), rs.getString("project_name")),
                partner(rs, "delivered_partner_id", "dp_name"),
                rs.getObject("replaced_by_equipment_id", UUID.class),
                rs.getString("rb_serial_no"),
                rs.getObject("replaces_id", UUID.class),
                OriginType.valueOf(rs.getString("origin_type")),
                rs.getObject("last_event_date", LocalDate.class),
                rs.getString("note"),
                warrantyStatus == null
                        ? null
                        : new WarrantySummary(
                                warrantyStatus,
                                rs.getObject("w_start", LocalDate.class),
                                rs.getObject("w_end", LocalDate.class)),
                rs.getInt("version"),
                null);
    }

    private static LocationRef location(ResultSet rs, String id, String code, String name, String type)
            throws SQLException {
        UUID value = rs.getObject(id, UUID.class);
        return value == null
                ? null
                : new LocationRef(value, rs.getString(code), rs.getString(name), rs.getString(type));
    }

    private static PartnerRef partner(ResultSet rs, String id, String name) throws SQLException {
        UUID value = rs.getObject(id, UUID.class);
        return value == null ? null : new PartnerRef(value, rs.getString(name));
    }

    private static EquipmentStatus status(String value) {
        return value == null ? null : EquipmentStatus.valueOf(value);
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
