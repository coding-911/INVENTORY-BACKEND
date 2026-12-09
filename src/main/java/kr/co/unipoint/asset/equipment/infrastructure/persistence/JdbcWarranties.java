package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import java.sql.Date;
import java.time.LocalDate;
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

    @Override
    public void inheritWithDates(
            UUID fromEquipmentId,
            UUID toEquipmentId,
            LocalDate startDate,
            LocalDate endDate,
            String reason,
            UUID actorId) {
        LocalDate[] inherited = jdbc.sql("""
                        SELECT start_date, end_date FROM equipment.warranties
                        WHERE equipment_id = :from
                        ORDER BY created_at
                        LIMIT 1
                        """)
                .param("from", fromEquipmentId)
                .query((rs, n) ->
                        new LocalDate[] {toLocalDate(rs.getDate("start_date")), toLocalDate(rs.getDate("end_date"))})
                .optional()
                .orElse(new LocalDate[2]);
        UUID warrantyId = jdbc.sql("""
                        INSERT INTO equipment.warranties
                            (equipment_id, status, start_date, end_date, basis, inherited_from_equipment_id, created_by)
                        VALUES (:to, 'CONFIRMED', :start, :end, 'MANUAL', :from, :actor)
                        RETURNING id
                        """)
                .param("to", toEquipmentId)
                .param("start", startDate)
                .param("end", endDate)
                .param("from", fromEquipmentId)
                .param("actor", actorId)
                .query(UUID.class)
                .single();
        jdbc.sql("""
                        INSERT INTO equipment.warranty_changes
                            (warranty_id, old_start_date, old_end_date, new_start_date, new_end_date, reason, changed_by)
                        VALUES (:warranty, :oldStart, :oldEnd, :start, :end, :reason, :actor)
                        """)
                .param("warranty", warrantyId)
                .param("oldStart", inherited[0])
                .param("oldEnd", inherited[1])
                .param("start", startDate)
                .param("end", endDate)
                .param("reason", reason)
                .param("actor", actorId)
                .update();
    }

    @Override
    public void removeInherited(UUID fromEquipmentId, UUID toEquipmentId) {
        jdbc.sql("""
                        DELETE FROM equipment.warranty_changes c
                        USING equipment.warranties w
                        WHERE c.warranty_id = w.id AND w.equipment_id = :to AND w.inherited_from_equipment_id = :from
                        """).param("from", fromEquipmentId).param("to", toEquipmentId).update();
        jdbc.sql("""
                        DELETE FROM equipment.warranties
                        WHERE equipment_id = :to AND inherited_from_equipment_id = :from
                        """).param("from", fromEquipmentId).param("to", toEquipmentId).update();
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }
}
