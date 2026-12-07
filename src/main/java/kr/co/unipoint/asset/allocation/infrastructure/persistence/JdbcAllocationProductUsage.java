package kr.co.unipoint.asset.allocation.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 배정(상태 무관)이 가리키는 제품은 이력이 있다. 사용 중지를 막는 남은 양 중 활성 배정 수를 맡는다(INV-71). {@code ix_allocations_product_id}로 찾는다. */
@Component
class JdbcAllocationProductUsage implements ProductUsage {

    private final JdbcClient jdbc;

    JdbcAllocationProductUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> withHistory(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("SELECT DISTINCT product_id FROM allocation.allocations WHERE product_id IN (:ids)")
                        .param("ids", productIds)
                        .query(UUID.class)
                        .list());
    }

    @Override
    public ProductOpenUsage openUsage(UUID productId) {
        long active = jdbc.sql(
                        "SELECT count(*) FROM allocation.allocations WHERE product_id = :id AND status = 'ACTIVE'")
                .param("id", productId)
                .query(Long.class)
                .single();
        return new ProductOpenUsage(0, 0, active, 0);
    }
}
