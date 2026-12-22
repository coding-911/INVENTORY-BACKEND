package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.product.application.CategoryQueries;
import kr.co.unipoint.asset.product.application.CategoryView;
import kr.co.unipoint.asset.product.domain.Category;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@code product.product_categories} 읽기. */
@Component
class JdbcCategoryQueries implements CategoryQueries {

    /** 삭제한 제품도 품목군을 가리키므로 센다(품목군 삭제 검사와 같다). */
    private static final String COLUMNS = """
            SELECT id, code, name, sort_order, is_active,
                   EXISTS (SELECT 1 FROM product.products p WHERE p.category_id = product_categories.id) AS has_products
            FROM product.product_categories WHERE deleted_at IS NULL
            """;

    /** 품목군 목록에서 정렬할 수 있는 항목 (API 목록 "품목군 목록"). */
    static final SortColumns SORT =
            new SortColumns(Map.of("sortOrder", "sort_order", "code", "code", "name", "name"), "id");

    private final JdbcClient jdbc;

    JdbcCategoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<CategoryView> findPage(String keyword, Boolean active, Pageable pageable) {
        String where = "";
        Map<String, Object> params = new HashMap<>();
        if (keyword != null) {
            where += "AND (code ILIKE :pattern ESCAPE '\\' OR name ILIKE :pattern ESCAPE '\\')\n";
            params.put("pattern", "%" + escapeLike(keyword) + "%");
        }
        if (active != null) {
            where += "AND is_active = :active\n";
            params.put("active", active);
        }
        long total = jdbc.sql("SELECT count(*) FROM product.product_categories WHERE deleted_at IS NULL\n" + where)
                .params(params)
                .query(Long.class)
                .single();
        List<CategoryView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + where + SORT.orderBy(pageable.getSort()) + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcCategoryQueries::category)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<CategoryView> findById(UUID id) {
        return jdbc.sql(COLUMNS + "AND id = :id")
                .param("id", id)
                .query(JdbcCategoryQueries::category)
                .optional();
    }

    @Override
    public int nextSortOrder() {
        // 상한에 닿았으면 더하지 않고 상한을 준다. 같은 순서끼리는 코드 순으로 보인다
        return jdbc.sql("""
                        SELECT LEAST(COALESCE(MAX(sort_order), 0), :max - 1) + 1
                        FROM product.product_categories WHERE deleted_at IS NULL
                        """)
                .param("max", Category.MAX_SORT_ORDER)
                .query(Integer.class)
                .single();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static CategoryView category(ResultSet rs, int rowNum) throws SQLException {
        return new CategoryView(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getInt("sort_order"),
                rs.getBoolean("is_active"),
                rs.getBoolean("has_products"));
    }
}
