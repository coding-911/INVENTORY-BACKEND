package kr.co.unipoint.asset.product.infrastructure.persistence;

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
import kr.co.unipoint.asset.product.application.ProductChangeView;
import kr.co.unipoint.asset.product.application.ProductFilter;
import kr.co.unipoint.asset.product.application.ProductQueries;
import kr.co.unipoint.asset.product.application.ProductView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 제품 화면의 {@code product.products}·{@code product.product_changes} 읽기 (테이블 정의서 3.3). 삭제된 제품은 없는 것으로 본다.
 *
 * <p>제품은 수천 건 규모다. 검색어 조건(부분 일치)은 인덱스 없이 훑고, 품목군 조건은 {@code ix_products_category_id}, 변경 이력은 {@code
 * ix_product_changes_product_id}를 쓴다.
 */
@Component
class JdbcProductQueries implements ProductQueries {

    /** 기록 시각은 서울 시간으로 보낸다 (API 명세서 1.8). */
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String FROM = """
            FROM product.products p
            JOIN product.product_categories c ON c.id = p.category_id
            WHERE p.deleted_at IS NULL
            """;

    private static final String COLUMNS = """
            SELECT p.id, p.item_code, p.product_name, p.model_name, p.manufacturer, p.component_role, p.specification,
                   p.unit, p.serial_managed, p.is_active, p.note, p.created_at, p.updated_at, p.version,
                   c.id AS category_id, c.code AS category_code, c.name AS category_name
            """;

    /** 제품 목록에서 정렬할 수 있는 항목 (API 목록 "제품 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "itemCode", "p.item_code",
                    "productName", "p.product_name",
                    "modelName", "p.model_name",
                    "manufacturer", "p.manufacturer",
                    "createdAt", "p.created_at"),
            "p.id");

    private final JdbcClient jdbc;

    JdbcProductQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<ProductView> findPage(ProductFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.keyword() != null) {
            conditions.add("(p.item_code ILIKE :pattern ESCAPE '\\' OR p.product_name ILIKE :pattern ESCAPE '\\'"
                    + " OR p.model_name ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
            params.put("exact", filter.keyword());
        }
        if (!filter.categoryIds().isEmpty()) {
            conditions.add("p.category_id IN (:categoryIds)");
            params.put("categoryIds", filter.categoryIds());
        }
        if (filter.active() != null) {
            conditions.add("p.is_active = :active");
            params.put("active", filter.active());
        }
        if (filter.serialManaged() != null) {
            conditions.add("p.serial_managed = :serialManaged");
            params.put("serialManaged", filter.serialManaged());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy = SORT.orderBy(
                pageable.getSort(),
                filter.keyword() == null
                        ? null
                        : "(lower(p.item_code) = lower(:exact) OR lower(p.product_name) = lower(:exact)"
                                + " OR lower(p.model_name) = lower(:exact))");

        long total = jdbc.sql("SELECT count(*) " + FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        List<ProductView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcProductQueries::product)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<ProductView> findById(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "AND p.id = :id")
                .param("id", id)
                .query(JdbcProductQueries::product)
                .optional();
    }

    @Override
    public Page<ProductChangeView.Row> findChanges(UUID productId, Pageable pageable) {
        long total = jdbc.sql("SELECT count(*) FROM product.product_changes WHERE product_id = :productId")
                .param("productId", productId)
                .query(Long.class)
                .single();
        List<ProductChangeView.Row> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT id, field_name, old_value, new_value, reason, changed_by, changed_at
                                FROM product.product_changes
                                WHERE product_id = :productId
                                ORDER BY changed_at DESC, id DESC
                                LIMIT :limit OFFSET :offset
                                """)
                        .param("productId", productId)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query((rs, rowNum) -> new ProductChangeView.Row(
                                rs.getObject("id", UUID.class),
                                rs.getString("field_name"),
                                rs.getString("old_value"),
                                rs.getString("new_value"),
                                rs.getString("reason"),
                                rs.getObject("changed_by", UUID.class),
                                seoul(rs.getObject("changed_at", OffsetDateTime.class))))
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static ProductView product(ResultSet rs, int rowNum) throws SQLException {
        return new ProductView(
                rs.getObject("id", UUID.class),
                rs.getString("item_code"),
                rs.getString("product_name"),
                rs.getString("model_name"),
                new ProductView.Category(
                        rs.getObject("category_id", UUID.class),
                        rs.getString("category_code"),
                        rs.getString("category_name")),
                rs.getString("manufacturer"),
                rs.getString("component_role"),
                rs.getString("specification"),
                rs.getString("unit"),
                rs.getBoolean("serial_managed"),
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
