package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.equipment.application.EquipmentView.PartnerRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProductRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProjectRef;
import kr.co.unipoint.asset.equipment.application.WarrantyFilter;
import kr.co.unipoint.asset.equipment.application.WarrantyQueries;
import kr.co.unipoint.asset.equipment.application.WarrantyView;
import kr.co.unipoint.asset.equipment.application.WarrantyView.UserRef;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantyChange;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantyEquipment;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantySource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link WarrantyQueries}의 JdbcClient 구현. 장비에서 출발해 보증 행을 붙인다(행이 없으면 미확인). 제품·거래처·프로젝트는 아래 모듈 테이블을 JOIN해 이름을
 * 붙인다.
 */
@Component
class JdbcWarrantyQueries implements WarrantyQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String COLUMNS = """
            SELECT q.id, q.serial_no, q.status, q.product_id, p.item_code, p.product_name, p.unit,
                   q.delivered_partner_id, dp.partner_name AS dp_name, q.project_id, pj.project_code, pj.project_name,
                   q.replaced_by_equipment_id, rb.serial_no AS rb_serial_no,
                   COALESCE(w.status, 'UNKNOWN') AS w_status, w.start_date, w.end_date, w.basis,
                   w.inherited_from_equipment_id, src.serial_no AS src_serial_no, w.note, w.version
            """;

    /** 입고 취소된 장비는 없던 것으로 본다. */
    private static final String FROM = """
            FROM equipment.equipment q
            JOIN product.products p ON p.id = q.product_id
            LEFT JOIN equipment.warranties w ON w.equipment_id = q.id
            LEFT JOIN equipment.equipment src ON src.id = w.inherited_from_equipment_id
            LEFT JOIN equipment.equipment rb ON rb.id = q.replaced_by_equipment_id
            LEFT JOIN partner.partners dp ON dp.id = q.delivered_partner_id
            LEFT JOIN project.projects pj ON pj.id = q.project_id
            WHERE q.status <> 'RECEIPT_CANCELLED'
            """;

    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "endDate", "w.end_date",
                    "startDate", "w.start_date",
                    "serialNo", "q.serial_no",
                    "itemCode", "p.item_code",
                    "productName", "p.product_name"),
            "q.id");

    private final JdbcClient jdbc;

    JdbcWarrantyQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<WarrantyView> findPage(WarrantyFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.status() != null) {
            conditions.add("COALESCE(w.status, 'UNKNOWN') = :status");
            params.put("status", filter.status());
        }
        if (filter.endDateFrom() != null) {
            conditions.add("w.end_date >= :endDateFrom");
            params.put("endDateFrom", filter.endDateFrom());
        }
        if (filter.endDateTo() != null) {
            conditions.add("w.end_date <= :endDateTo");
            params.put("endDateTo", filter.endDateTo());
        }
        if (filter.productId() != null) {
            conditions.add("q.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.projectId() != null) {
            conditions.add("q.project_id = :projectId");
            params.put("projectId", filter.projectId());
        }
        if (filter.deliveredPartnerId() != null) {
            conditions.add("q.delivered_partner_id = :deliveredPartnerId");
            params.put("deliveredPartnerId", filter.deliveredPartnerId());
        }
        if (filter.serialNo() != null) {
            conditions.add("q.serial_no ILIKE :serialNo");
            params.put("serialNo", "%" + escapeLike(filter.serialNo()) + "%");
        }
        if (filter.inherited() != null) {
            conditions.add(
                    filter.inherited()
                            ? "w.inherited_from_equipment_id IS NOT NULL"
                            : "w.inherited_from_equipment_id IS NULL");
        }
        if (!filter.equipmentStatuses().isEmpty()) {
            conditions.add("q.status IN (:equipmentStatuses)");
            params.put(
                    "equipmentStatuses",
                    filter.equipmentStatuses().stream().map(Enum::name).toList());
        }
        if (filter.expiringFrom() != null) {
            conditions.add("w.end_date BETWEEN :expiringFrom AND :expiringTo");
            conditions.add("q.status IN ('DELIVERED', 'TEMP_INSTALLED')");
            params.put("expiringFrom", filter.expiringFrom());
            params.put("expiringTo", filter.expiringTo());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        long total = jdbc.sql("""
                        SELECT count(*)
                        FROM equipment.equipment q
                        JOIN product.products p ON p.id = q.product_id
                        LEFT JOIN equipment.warranties w ON w.equipment_id = q.id
                        WHERE q.status <> 'RECEIPT_CANCELLED'
                        """ + where).params(params).query(Long.class).single();
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by("endDate", "itemCode", "serialNo");
        List<WarrantyView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + where + SORT.orderBy(sort) + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, n) -> warranty(rs))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<WarrantyView> find(UUID equipmentId) {
        return jdbc.sql(COLUMNS + FROM + "AND q.id = :id")
                .param("id", equipmentId)
                .query((rs, n) -> warranty(rs))
                .optional();
    }

    @Override
    public List<WarrantyChange> findChanges(UUID equipmentId) {
        return jdbc.sql("""
                        SELECT c.old_start_date, c.old_end_date, c.new_start_date, c.new_end_date, c.reason,
                               c.changed_by, u.name AS changed_by_name, c.changed_at
                        FROM equipment.warranty_changes c
                        JOIN equipment.warranties w ON w.id = c.warranty_id
                        LEFT JOIN auth.users u ON u.id = c.changed_by
                        WHERE w.equipment_id = :id
                        ORDER BY c.changed_at DESC, c.id DESC
                        """)
                .param("id", equipmentId)
                .query((rs, n) -> new WarrantyChange(
                        rs.getObject("old_start_date", LocalDate.class),
                        rs.getObject("old_end_date", LocalDate.class),
                        rs.getObject("new_start_date", LocalDate.class),
                        rs.getObject("new_end_date", LocalDate.class),
                        rs.getString("reason"),
                        new UserRef(rs.getObject("changed_by", UUID.class), rs.getString("changed_by_name")),
                        rs.getObject("changed_at", OffsetDateTime.class)
                                .atZoneSameInstant(SEOUL)
                                .toOffsetDateTime()))
                .list();
    }

    private static WarrantyView warranty(ResultSet rs) throws SQLException {
        UUID partnerId = rs.getObject("delivered_partner_id", UUID.class);
        UUID projectId = rs.getObject("project_id", UUID.class);
        UUID sourceId = rs.getObject("inherited_from_equipment_id", UUID.class);
        Object version = rs.getObject("version");
        return new WarrantyView(
                new WarrantyEquipment(
                        rs.getObject("id", UUID.class),
                        rs.getString("serial_no"),
                        new ProductRef(
                                rs.getObject("product_id", UUID.class),
                                rs.getString("item_code"),
                                rs.getString("product_name"),
                                rs.getString("unit")),
                        rs.getString("status"),
                        partnerId == null ? null : new PartnerRef(partnerId, rs.getString("dp_name")),
                        projectId == null
                                ? null
                                : new ProjectRef(projectId, rs.getString("project_code"), rs.getString("project_name")),
                        rs.getObject("replaced_by_equipment_id", UUID.class),
                        rs.getString("rb_serial_no")),
                rs.getString("w_status"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class),
                rs.getString("basis"),
                sourceId == null ? null : new WarrantySource(sourceId, rs.getString("src_serial_no")),
                rs.getString("note"),
                version == null ? null : ((Number) version).intValue(),
                null);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
