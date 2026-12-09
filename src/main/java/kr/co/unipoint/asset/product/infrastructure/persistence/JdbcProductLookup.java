package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.product.api.BundleSnapshot;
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
    public Set<UUID> lockCategories(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT id FROM product.product_categories WHERE id IN (:ids) AND deleted_at IS NULL ORDER BY id FOR SHARE
                        """).param("ids", ids).query(UUID.class).list());
    }

    @Override
    public Optional<BundleSnapshot> lockBundle(UUID id) {
        return jdbc.sql("SELECT is_active FROM product.bundles WHERE id = :id AND deleted_at IS NULL FOR SHARE")
                .param("id", id)
                .query(Boolean.class)
                .optional()
                .map(active -> new BundleSnapshot(
                        id,
                        active,
                        jdbc
                                .sql(
                                        "SELECT product_id, quantity_per_set FROM product.bundle_components WHERE bundle_id = :id")
                                .param("id", id)
                                .query((rs, n) -> Map.entry(
                                        rs.getObject("product_id", UUID.class), rs.getInt("quantity_per_set")))
                                .list()
                                .stream()
                                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))));
    }
}
