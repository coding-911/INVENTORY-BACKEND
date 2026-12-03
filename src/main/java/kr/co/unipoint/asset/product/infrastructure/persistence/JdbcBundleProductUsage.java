package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 구성 묶음이 가리키는 제품 ({@code product.bundle_components}). 묶음은 product 모듈 안이라 product가 직접 구현한다. 삭제된 묶음은 세지
 * 않는다(ADR-13: 삭제된 것만 가리키면 이력이 아니다). 사용 중지를 막는 남은 양은 없다.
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
                jdbc.sql("""
                                SELECT DISTINCT c.product_id FROM product.bundle_components c
                                JOIN product.bundles b ON b.id = c.bundle_id
                                WHERE c.product_id IN (:ids) AND b.deleted_at IS NULL
                                """).param("ids", productIds).query(UUID.class).list());
    }
}
