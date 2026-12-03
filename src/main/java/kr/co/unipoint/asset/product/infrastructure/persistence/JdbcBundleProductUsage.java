package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 구성 묶음이 가리키는 제품 ({@code product.bundle_components}). 묶음은 product 모듈 안이라 product가 직접 구현한다. 삭제된 묶음은 되돌리지
 * 않지만(1.9절) 이력으로 센다. 사용 중지를 막는 남은 양은 없다.
 */
@Component
class JdbcBundleProductUsage implements ProductUsage {

    private final JdbcClient jdbc;

    JdbcBundleProductUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> withHistory(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("SELECT DISTINCT product_id FROM product.bundle_components WHERE product_id IN (:ids)")
                        .param("ids", productIds)
                        .query(UUID.class)
                        .list());
    }
}
