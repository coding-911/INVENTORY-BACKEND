package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.ReturnTargets;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link ReturnTargets}의 JdbcClient 구현. 장비 표는 읽기만 한다(docs/dev/directory-structure.md 규칙). */
@Repository
class JdbcReturnTargets implements ReturnTargets {

    /** 교체 연결을 거슬러 올라가는 깊이 한도. 실제로는 몇 번이면 끝난다. */
    private static final int MAX_DEPTH = 20;

    private final JdbcClient jdbc;

    JdbcReturnTargets(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, Target> forEquipment(Collection<UUID> equipmentIds) {
        if (equipmentIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Target> result = new HashMap<>();
        jdbc.sql("""
                        WITH RECURSIVE chain AS (
                            SELECT e.id AS start_id, e.id AS equipment_id, e.product_id, e.project_id, e.delivered_partner_id,
                                0 AS depth
                            FROM equipment.equipment e
                            WHERE e.id IN (:ids)
                            UNION ALL
                            SELECT c.start_id, p.id, c.product_id, c.project_id, c.delivered_partner_id, c.depth + 1
                            FROM chain c
                            JOIN equipment.equipment p ON p.replaced_by_equipment_id = c.equipment_id
                            WHERE c.depth < :maxDepth
                        )
                        SELECT DISTINCT ON (c.start_id)
                            c.start_id, c.product_id, c.project_id, c.delivered_partner_id, t.line_id, t.delivery_id
                        FROM chain c
                        LEFT JOIN LATERAL (
                            SELECT dl.id AS line_id, d.id AS delivery_id
                            FROM delivery.delivery_lines dl
                            JOIN delivery.deliveries d ON d.id = dl.delivery_id
                            WHERE dl.equipment_id = c.equipment_id
                              AND dl.returned_quantity < dl.quantity
                              AND d.status = 'POSTED'
                              AND d.project_id = c.project_id
                              AND d.customer_partner_id = c.delivered_partner_id
                            ORDER BY d.delivery_date DESC, d.id DESC
                            LIMIT 1
                        ) t ON true
                        ORDER BY c.start_id, (t.line_id IS NULL), c.depth
                        """).param("ids", equipmentIds).param("maxDepth", MAX_DEPTH).query(rs -> {
            UUID id = rs.getObject("start_id", UUID.class);
            result.put(
                    id,
                    new Target(
                            id,
                            rs.getObject("product_id", UUID.class),
                            rs.getObject("project_id", UUID.class),
                            rs.getObject("delivered_partner_id", UUID.class),
                            rs.getObject("line_id", UUID.class),
                            rs.getObject("delivery_id", UUID.class)));
        });
        return result;
    }

    @Override
    public Map<UUID, UUID> deliveriesOf(Collection<UUID> deliveryLineIds) {
        if (deliveryLineIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, UUID> result = new HashMap<>();
        jdbc.sql("SELECT id, delivery_id FROM delivery.delivery_lines WHERE id IN (:ids)")
                .param("ids", deliveryLineIds)
                .query(rs -> {
                    result.put(rs.getObject("id", UUID.class), rs.getObject("delivery_id", UUID.class));
                });
        return result;
    }
}
