package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.api.LocationUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 원장·실사 범위·실사 줄이 가리키는 위치는 이력이 있다. 현재 재고 행은 원장 없이 생기지 않으므로 원장으로 본다. */
@Component
class JdbcInventoryLocationUsage implements LocationUsage {

    private final JdbcClient jdbc;

    JdbcInventoryLocationUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> withHistory(Collection<UUID> locationIds) {
        if (locationIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("""
                        SELECT location_id FROM inventory.ledger_entries WHERE location_id IN (:ids)
                        UNION
                        SELECT location_id FROM inventory.stock_count_scopes WHERE location_id IN (:ids)
                        UNION
                        SELECT location_id FROM inventory.stock_count_lines WHERE location_id IN (:ids)
                        """).param("ids", locationIds).query(UUID.class).list());
    }
}
