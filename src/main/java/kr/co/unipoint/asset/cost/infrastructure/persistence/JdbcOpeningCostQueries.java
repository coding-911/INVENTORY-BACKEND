package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.OpeningCostFilter;
import kr.co.unipoint.asset.cost.application.OpeningCostQueries;
import kr.co.unipoint.asset.cost.application.OpeningCostView;
import kr.co.unipoint.asset.cost.application.OpeningCostView.EquipmentRef;
import kr.co.unipoint.asset.cost.application.OpeningCostView.LocationRef;
import kr.co.unipoint.asset.cost.application.OpeningCostView.ProductRef;
import kr.co.unipoint.asset.cost.domain.OpeningCostBasis;
import kr.co.unipoint.asset.cost.domain.OpeningCostKind;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link OpeningCostQueries}의 JdbcClient 구현. 원장·위치·장비는 아래 모듈 테이블을 읽는다(조회 JOIN, directory-structure 5절). */
@Repository
class JdbcOpeningCostQueries implements OpeningCostQueries {

    private static final String FROM = """
            FROM inventory.ledger_entries e
            JOIN inventory.stock_transactions t ON t.id = e.transaction_id
            JOIN product.products p ON p.id = e.product_id
            JOIN warehouse.locations loc ON loc.id = e.location_id
            LEFT JOIN equipment.equipment q ON q.id = e.equipment_id
            LEFT JOIN cost.opening_costs c ON c.ledger_entry_id = e.id
            WHERE
            """ + JdbcOpeningCosts.COST_ENTRY;

    private static final String SELECT = """
            SELECT e.id, e.transaction_id, t.transaction_no, e.business_date, e.product_id, e.item_code_snapshot,
                   e.product_name_snapshot, p.unit, e.location_id, loc.location_code, loc.location_name, loc.location_type, e.stock_condition, e.equipment_id,
                   q.serial_no, e.quantity_delta, c.unit_cost, c.currency, c.exchange_rate, c.exchange_rate_date,
                   c.unit_cost_krw, c.note, c.attribution_basis, c.attribution_date, c.version
            """;

    private static final String ORDER = " ORDER BY e.business_date, t.transaction_no, e.line_no, e.id";

    private final JdbcClient jdbc;

    JdbcOpeningCostQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<OpeningCostView> findPage(OpeningCostKind kind, OpeningCostFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        params.put("transactionType", kind.transactionType());
        if (filter.transactionId() != null) {
            conditions.add("e.transaction_id = :transactionId");
            params.put("transactionId", filter.transactionId());
        }
        if (Boolean.TRUE.equals(filter.missing())) {
            conditions.add("c.ledger_entry_id IS NULL");
        }
        if (filter.keyword() != null && !filter.keyword().isBlank()) {
            conditions.add("(e.item_code_snapshot ILIKE :keyword ESCAPE '\\' OR e.product_name_snapshot ILIKE :keyword"
                    + " ESCAPE '\\' OR q.serial_no ILIKE :keyword ESCAPE '\\')");
            params.put("keyword", "%" + escapeLike(filter.keyword().strip()) + "%");
        }
        String where = FROM + conditions.stream().map(c -> " AND " + c).reduce("", String::concat);
        long total = jdbc.sql("SELECT count(*) " + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, total);
        }
        ClosedPeriods closed = ClosedPeriods.read(jdbc);
        List<OpeningCostView> items = jdbc.sql(SELECT + where + ORDER + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, n) -> view(rs, closed))
                .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public List<OpeningCostView> findByIds(OpeningCostKind kind, Collection<UUID> ledgerEntryIds) {
        if (ledgerEntryIds.isEmpty()) {
            return List.of();
        }
        ClosedPeriods closed = ClosedPeriods.read(jdbc);
        return jdbc.sql(SELECT + FROM + " AND e.id IN (:ids)" + ORDER)
                .param("ids", ledgerEntryIds)
                .param("transactionType", kind.transactionType())
                .query((rs, n) -> view(rs, closed))
                .list();
    }

    private static OpeningCostView view(ResultSet rs, ClosedPeriods closed) throws SQLException {
        UUID equipmentId = rs.getObject("equipment_id", UUID.class);
        BigDecimal unitCost = rs.getObject("unit_cost", BigDecimal.class);
        int quantity = rs.getInt("quantity_delta");
        LocalDate businessDate = rs.getObject("business_date", LocalDate.class);
        String basis = rs.getString("attribution_basis");
        String currency = rs.getString("currency");
        BigDecimal krw = rs.getObject("unit_cost_krw", BigDecimal.class);
        LocalDate attributionDate = rs.getObject("attribution_date", LocalDate.class);
        String period =
                unitCost == null ? null : ClosedPeriods.period("MANUAL".equals(basis) ? attributionDate : businessDate);
        return new OpeningCostView(
                rs.getObject("id", UUID.class),
                rs.getObject("transaction_id", UUID.class),
                rs.getString("transaction_no"),
                businessDate,
                new ProductRef(
                        rs.getObject("product_id", UUID.class),
                        rs.getString("item_code_snapshot"),
                        rs.getString("product_name_snapshot"),
                        rs.getString("unit")),
                new LocationRef(
                        rs.getObject("location_id", UUID.class),
                        rs.getString("location_code"),
                        rs.getString("location_name"),
                        rs.getString("location_type")),
                rs.getString("stock_condition"),
                equipmentId == null ? null : new EquipmentRef(equipmentId, rs.getString("serial_no")),
                quantity,
                unitCost,
                currency == null ? null : currency.trim(),
                rs.getObject("exchange_rate", BigDecimal.class),
                rs.getObject("exchange_rate_date", LocalDate.class),
                krw,
                krw == null
                        ? null
                        : krw.multiply(BigDecimal.valueOf(quantity))
                                .setScale(0, RoundingMode.HALF_UP)
                                .setScale(2),
                rs.getString("note"),
                basis == null ? null : OpeningCostBasis.valueOf(basis),
                attributionDate,
                period,
                closed.contains(period),
                rs.getObject("version", Integer.class));
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
