package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link ProductLookup} 구현. id 순서로 잠가 여러 처리가 같은 제품들을 다른 순서로 잠가 서로 기다리는 일을 막는다. */
@Component
class JdbcProductLookup implements ProductLookup {

    private final JdbcClient jdbc;

    JdbcProductLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, ProductSnapshot> lockForStock(Collection<UUID> ids) {
        Map<UUID, ProductSnapshot> result = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT id, item_code, product_name, serial_managed, is_active FROM product.products
                        WHERE id IN (:ids) AND deleted_at IS NULL
                        ORDER BY id
                        FOR SHARE
                        """)
                .param("ids", ids)
                .query((rs, n) -> new ProductSnapshot(
                        rs.getObject("id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("product_name"),
                        rs.getBoolean("serial_managed"),
                        rs.getBoolean("is_active")))
                .list()
                .forEach(p -> result.put(p.id(), p));
        return result;
    }

    @Override
    public Optional<List<UUID>> productsOf(UUID id) {
        boolean exists = jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM product.product_categories WHERE id = :id AND deleted_at IS NULL)")
                .param("id", id)
                .query(Boolean.class)
                .single();
        if (!exists) {
            return Optional.empty();
        }
        return Optional.of(
                jdbc.sql("SELECT id FROM product.products WHERE category_id = :id AND deleted_at IS NULL ORDER BY id")
                        .param("id", id)
                        .query(UUID.class)
                        .list());
    }
}
