package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.BundleUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 납품 회차가 가리키는 구성 묶음 ({@code ix_deliveries_bundle_id}). 취소된 회차도 이력이다. */
@Component
class JdbcDeliveryBundleUsage implements BundleUsage {

    private final JdbcClient jdbc;

    JdbcDeliveryBundleUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> withHistory(Collection<UUID> bundleIds) {
        if (bundleIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT DISTINCT bundle_id FROM delivery.deliveries WHERE bundle_id IN (:ids)")
                .param("ids", bundleIds)
                .query(UUID.class)
                .list());
    }
}
