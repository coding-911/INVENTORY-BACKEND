package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.Warranties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link Warranties}의 JdbcClient 구현. */
@Repository
class JdbcWarranties implements Warranties {

    private final JdbcClient jdbc;

    JdbcWarranties(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void inherit(UUID fromEquipmentId, UUID toEquipmentId, UUID actorId) {
        jdbc.sql("""
                        INSERT INTO equipment.warranties
                            (equipment_id, status, start_date, end_date, basis, inherited_from_equipment_id, created_by)
                        SELECT :to, w.status, w.start_date, w.end_date, w.basis, w.equipment_id, :actor
                        FROM equipment.warranties w
                        WHERE w.equipment_id = :from
                        """)
                .param("from", fromEquipmentId)
                .param("to", toEquipmentId)
                .param("actor", actorId)
                .update();
    }
}
