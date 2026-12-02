package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.product.application.CategoryQueries;
import kr.co.unipoint.asset.product.application.CategoryView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@code product.product_categories} 읽기. 품목군은 몇 개뿐이라 페이지가 없다. 순서가 같으면 코드 순. */
@Component
class JdbcCategoryQueries implements CategoryQueries {

    private static final String COLUMNS =
            "SELECT id, code, name, sort_order, is_active FROM product.product_categories WHERE deleted_at IS NULL\n";

    private final JdbcClient jdbc;

    JdbcCategoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CategoryView> findAll(Boolean active) {
        if (active == null) {
            return jdbc.sql(COLUMNS + "ORDER BY sort_order, code")
                    .query(JdbcCategoryQueries::category)
                    .list();
        }
        return jdbc.sql(COLUMNS + "AND is_active = :active ORDER BY sort_order, code")
                .param("active", active)
                .query(JdbcCategoryQueries::category)
                .list();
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
        return jdbc.sql(
                        "SELECT COALESCE(MAX(sort_order), 0) + 1 FROM product.product_categories WHERE deleted_at IS NULL")
                .query(Integer.class)
                .single();
    }

    private static CategoryView category(ResultSet rs, int rowNum) throws SQLException {
        return new CategoryView(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getInt("sort_order"),
                rs.getBoolean("is_active"));
    }
}
