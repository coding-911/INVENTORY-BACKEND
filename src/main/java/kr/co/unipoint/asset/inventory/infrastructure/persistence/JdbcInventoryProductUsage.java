package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 원장이 가리키는 제품은 이력이 있다. 현재 재고 행은 원장 없이 생기지 않으므로 원장만 본다({@code ix_ledger_entries_product_id}). 사용 중지를 막는 남은 양 중
 * 현재 재고 합계를 맡는다(INV-71).
 */
@Component
class JdbcInventoryProductUsage implements ProductUsage {

    private final JdbcClient jdbc;

    JdbcInventoryProductUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> withHistory(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("""
                        SELECT DISTINCT product_id FROM inventory.ledger_entries WHERE product_id IN (:ids)
                        """).param("ids", productIds).query(UUID.class).list());
    }

    @Override
    public List<String> countingCategories(Collection<UUID> categoryIds) {
        if (categoryIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT DISTINCT sc.count_no
                        FROM inventory.stock_count_scopes s
                        JOIN inventory.stock_counts sc ON sc.id = s.count_id AND sc.status IN ('IN_PROGRESS', 'REVIEW')
                        WHERE s.category_id IN (:ids)
                        ORDER BY sc.count_no
                        """).param("ids", categoryIds).query(String.class).list();
    }

    @Override
    public ProductOpenUsage openUsage(UUID productId) {
        long stock = jdbc.sql("SELECT coalesce(sum(quantity), 0) FROM inventory.stock_balances WHERE product_id = :id")
                .param("id", productId)
                .query(Long.class)
                .single();
        return new ProductOpenUsage(stock, 0, 0, 0);
    }
}
