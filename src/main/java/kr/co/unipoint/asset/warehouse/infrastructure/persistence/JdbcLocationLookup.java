package kr.co.unipoint.asset.warehouse.infrastructure.persistence;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link LocationLookup} 구현. id 순서로 잠가 여러 처리가 같은 위치들을 다른 순서로 잠가 서로 기다리는 일을 막는다. */
@Component
class JdbcLocationLookup implements LocationLookup {

    private final JdbcClient jdbc;

    JdbcLocationLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, LocationSnapshot> lockForStock(Collection<UUID> ids) {
        Map<UUID, LocationSnapshot> result = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT id, location_type, is_active FROM warehouse.locations
                        WHERE id IN (:ids) AND deleted_at IS NULL
                        ORDER BY id
                        FOR SHARE
                        """)
                .param("ids", ids)
                .query((rs, n) -> new LocationSnapshot(
                        rs.getObject("id", UUID.class), rs.getString("location_type"), rs.getBoolean("is_active")))
                .list()
                .forEach(l -> result.put(l.id(), l));
        return result;
    }

    @Override
    public Optional<List<UUID>> locationsOf(UUID id) {
        boolean exists = jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM warehouse.warehouses WHERE id = :id AND deleted_at IS NULL)")
                .param("id", id)
                .query(Boolean.class)
                .single();
        if (!exists) {
            return Optional.empty();
        }
        return Optional.of(jdbc.sql(
                        "SELECT id FROM warehouse.locations WHERE warehouse_id = :id AND deleted_at IS NULL ORDER BY id")
                .param("id", id)
                .query(UUID.class)
                .list());
    }
}
