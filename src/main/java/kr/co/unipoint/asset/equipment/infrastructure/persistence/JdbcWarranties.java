package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.ExpiringWarranty;
import kr.co.unipoint.asset.equipment.domain.Warranties;
import kr.co.unipoint.asset.equipment.domain.WarrantyRecord;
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

    @Override
    public Optional<WarrantyRecord> findForUpdate(UUID equipmentId) {
        return jdbc.sql("""
                        SELECT id, status, start_date, end_date, basis, note, version
                        FROM equipment.warranties
                        WHERE equipment_id = :equipment
                        FOR UPDATE
                        """)
                .param("equipment", equipmentId)
                .query((rs, n) -> new WarrantyRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        toLocalDate(rs.getDate("start_date")),
                        toLocalDate(rs.getDate("end_date")),
                        rs.getString("basis"),
                        rs.getString("note"),
                        rs.getInt("version")))
                .optional();
    }

    @Override
    public UUID insert(
            UUID equipmentId,
            String status,
            LocalDate startDate,
            LocalDate endDate,
            String basis,
            String note,
            UUID actorId) {
        return jdbc.sql("""
                        INSERT INTO equipment.warranties (equipment_id, status, start_date, end_date, basis, note, created_by)
                        VALUES (:equipment, :status, :start, :end, :basis, :note, :actor)
                        RETURNING id
                        """)
                .param("equipment", equipmentId)
                .param("status", status)
                .param("start", startDate)
                .param("end", endDate)
                .param("basis", basis)
                .param("note", note)
                .param("actor", actorId)
                .query(UUID.class)
                .single();
    }

    @Override
    public void update(
            UUID warrantyId,
            String status,
            LocalDate startDate,
            LocalDate endDate,
            String basis,
            String note,
            UUID actorId) {
        jdbc.sql("""
                        UPDATE equipment.warranties
                        SET status = :status, start_date = :start, end_date = :end, basis = :basis, note = :note,
                            updated_at = now(), updated_by = :actor, version = version + 1
                        WHERE id = :id
                        """)
                .param("id", warrantyId)
                .param("status", status)
                .param("start", startDate)
                .param("end", endDate)
                .param("basis", basis)
                .param("note", note)
                .param("actor", actorId)
                .update();
    }

    @Override
    public void recordChange(
            UUID warrantyId,
            LocalDate oldStartDate,
            LocalDate oldEndDate,
            LocalDate newStartDate,
            LocalDate newEndDate,
            String reason,
            UUID actorId) {
        jdbc.sql("""
                        INSERT INTO equipment.warranty_changes
                            (warranty_id, old_start_date, old_end_date, new_start_date, new_end_date, reason, changed_by)
                        VALUES (:warranty, :oldStart, :oldEnd, :start, :end, :reason, :actor)
                        """)
                .param("warranty", warrantyId)
                .param("oldStart", oldStartDate)
                .param("oldEnd", oldEndDate)
                .param("start", newStartDate)
                .param("end", newEndDate)
                .param("reason", reason)
                .param("actor", actorId)
                .update();
    }

    @Override
    public List<ExpiringWarranty> lockExpiring(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT w.id, w.equipment_id, p.item_code, q.serial_no, w.end_date
                        FROM equipment.warranties w
                        JOIN equipment.equipment q ON q.id = w.equipment_id
                        JOIN product.products p ON p.id = q.product_id
                        WHERE w.end_date BETWEEN :from AND :to
                          AND w.expiry_notified_end_date IS DISTINCT FROM w.end_date
                          AND q.status IN ('DELIVERED', 'TEMP_INSTALLED')
                        ORDER BY w.end_date, p.item_code, q.serial_no, w.id
                        FOR UPDATE OF w SKIP LOCKED
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> new ExpiringWarranty(
                        rs.getObject("id", UUID.class),
                        rs.getObject("equipment_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("serial_no"),
                        toLocalDate(rs.getDate("end_date"))))
                .list();
    }

    @Override
    public void markNotified(Collection<UUID> warrantyIds) {
        if (warrantyIds.isEmpty()) {
            return;
        }
        jdbc.sql("UPDATE equipment.warranties SET expiry_notified_end_date = end_date WHERE id IN (:ids)")
                .param("ids", warrantyIds)
                .update();
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }
}
