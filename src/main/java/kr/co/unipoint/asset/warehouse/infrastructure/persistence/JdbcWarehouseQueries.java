package kr.co.unipoint.asset.warehouse.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.warehouse.application.LocationFilter;
import kr.co.unipoint.asset.warehouse.application.LocationView;
import kr.co.unipoint.asset.warehouse.application.LocationView.PartnerRef;
import kr.co.unipoint.asset.warehouse.application.LocationView.WarehouseRef;
import kr.co.unipoint.asset.warehouse.application.WarehouseFilter;
import kr.co.unipoint.asset.warehouse.application.WarehouseQueries;
import kr.co.unipoint.asset.warehouse.application.WarehouseView;
import kr.co.unipoint.asset.warehouse.domain.LocationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 창고·위치 화면의 {@code warehouse} 스키마 읽기 (테이블 정의서 3.6·3.7). 삭제된 창고·위치는 없는 것으로 본다. 상대 업체 이름은 partner 스키마라
 * 읽지 않는다(서비스가 {@code PartnerLookup}으로 채운다).
 *
 * <p>창고·위치는 수백 건 규모다. 검색어 조건(부분 일치)은 인덱스 없이 훑고, 창고·상대 업체 조건은 {@code ix_locations_warehouse_id}·{@code
 * ix_locations_partner_id}를 쓴다.
 */
@Component
class JdbcWarehouseQueries implements WarehouseQueries {

    /** 기록 시각은 서울 시간으로 보낸다 (API 명세서 1.8). */
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String WAREHOUSE_COLUMNS = """
            SELECT w.id, w.warehouse_code, w.warehouse_name, w.address, w.is_active, w.note,
                   w.created_at, w.updated_at, w.version,
                   EXISTS (SELECT 1 FROM warehouse.locations l
                           WHERE l.warehouse_id = w.id AND l.deleted_at IS NULL) AS has_locations
            FROM warehouse.warehouses w
            WHERE w.deleted_at IS NULL
            """;

    private static final String LOCATION_FROM = """
            FROM warehouse.locations l
            LEFT JOIN warehouse.warehouses w ON w.id = l.warehouse_id
            WHERE l.deleted_at IS NULL
            """;

    private static final String LOCATION_COLUMNS = """
            SELECT l.id, l.location_code, l.location_name, l.location_type, l.partner_id, l.zone, l.rack, l.shelf,
                   l.is_active, l.note, l.created_at, l.updated_at, l.version,
                   w.id AS w_id, w.warehouse_code AS w_code, w.warehouse_name AS w_name
            """;

    /** 창고 목록에서 정렬할 수 있는 항목 (API 목록 "창고 목록"). */
    static final SortColumns WAREHOUSE_SORT = new SortColumns(
            Map.of(
                    "warehouseCode", "w.warehouse_code",
                    "warehouseName", "w.warehouse_name",
                    "createdAt", "w.created_at"),
            "w.id");

    /** 위치 목록에서 정렬할 수 있는 항목 (API 목록 "위치 목록"). */
    static final SortColumns LOCATION_SORT = new SortColumns(
            Map.of(
                    "locationCode", "l.location_code",
                    "locationName", "l.location_name",
                    "locationType", "l.location_type",
                    "createdAt", "l.created_at"),
            "l.id");

    private final JdbcClient jdbc;

    JdbcWarehouseQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<WarehouseView> findWarehouses(WarehouseFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.keyword() != null) {
            conditions.add(
                    "(w.warehouse_code ILIKE :pattern ESCAPE '\\' OR w.warehouse_name ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
        }
        if (filter.active() != null) {
            conditions.add("w.is_active = :active");
            params.put("active", filter.active());
        }
        String where = and(conditions);
        long total = jdbc.sql("SELECT count(*) FROM warehouse.warehouses w WHERE w.deleted_at IS NULL\n" + where)
                .params(params)
                .query(Long.class)
                .single();
        List<WarehouseView> items = total == 0
                ? List.of()
                : jdbc.sql(WAREHOUSE_COLUMNS + where + WAREHOUSE_SORT.orderBy(pageable.getSort())
                                + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcWarehouseQueries::warehouse)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<WarehouseView> findWarehouse(UUID id) {
        return jdbc.sql(WAREHOUSE_COLUMNS + "AND w.id = :id")
                .param("id", id)
                .query(JdbcWarehouseQueries::warehouse)
                .optional();
    }

    @Override
    public Page<LocationView> findLocations(LocationFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.warehouseId() != null) {
            conditions.add("l.warehouse_id = :warehouseId");
            params.put("warehouseId", filter.warehouseId());
        }
        if (filter.partnerId() != null) {
            conditions.add("l.partner_id = :partnerId");
            params.put("partnerId", filter.partnerId());
        }
        if (!filter.types().isEmpty()) {
            conditions.add("l.location_type IN (:types)");
            params.put("types", filter.types().stream().map(LocationType::name).toList());
        }
        if (filter.keyword() != null) {
            conditions.add(
                    "(l.location_code ILIKE :pattern ESCAPE '\\' OR l.location_name ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
        }
        if (filter.active() != null) {
            conditions.add("l.is_active = :active");
            params.put("active", filter.active());
        }
        String where = and(conditions);
        long total = jdbc.sql("SELECT count(*) FROM warehouse.locations l WHERE l.deleted_at IS NULL\n" + where)
                .params(params)
                .query(Long.class)
                .single();
        List<LocationView> items = total == 0
                ? List.of()
                : jdbc.sql(LOCATION_COLUMNS + LOCATION_FROM + where + LOCATION_SORT.orderBy(pageable.getSort())
                                + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcWarehouseQueries::location)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<LocationView> findLocation(UUID id) {
        return jdbc.sql(LOCATION_COLUMNS + LOCATION_FROM + "AND l.id = :id")
                .param("id", id)
                .query(JdbcWarehouseQueries::location)
                .optional();
    }

    private static String and(List<String> conditions) {
        return conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static WarehouseView warehouse(ResultSet rs, int rowNum) throws SQLException {
        return new WarehouseView(
                rs.getObject("id", UUID.class),
                rs.getString("warehouse_code"),
                rs.getString("warehouse_name"),
                rs.getString("address"),
                rs.getBoolean("is_active"),
                rs.getString("note"),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"),
                rs.getBoolean("has_locations"));
    }

    private static LocationView location(ResultSet rs, int rowNum) throws SQLException {
        UUID warehouseId = rs.getObject("w_id", UUID.class);
        UUID partnerId = rs.getObject("partner_id", UUID.class);
        return new LocationView(
                rs.getObject("id", UUID.class),
                rs.getString("location_code"),
                rs.getString("location_name"),
                LocationType.valueOf(rs.getString("location_type")),
                warehouseId == null
                        ? null
                        : new WarehouseRef(warehouseId, rs.getString("w_code"), rs.getString("w_name")),
                partnerId == null ? null : new PartnerRef(partnerId, null),
                rs.getString("zone"),
                rs.getString("rack"),
                rs.getString("shelf"),
                rs.getBoolean("is_active"),
                false,
                rs.getString("note"),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
