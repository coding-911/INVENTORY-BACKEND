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
        Source source = source(fromEquipmentId);
        Optional<WarrantyRecord> current = findForUpdate(toEquipmentId);
        if (current.isEmpty()) {
            jdbc.sql("""
                            INSERT INTO equipment.warranties
                                (equipment_id, status, start_date, end_date, basis, inherited_from_equipment_id, created_by)
                            VALUES (:to, :status, :start, :end, :basis, :from, :actor)
                            """)
                    .param("to", toEquipmentId)
                    .param("status", source.status())
                    .param("start", source.startDate())
                    .param("end", source.endDate())
                    .param("basis", source.basis())
                    .param("from", fromEquipmentId)
                    .param("actor", actorId)
                    .update();
            return;
        }
        WarrantyRecord before = current.get();
        replaceInherited(
                before.id(),
                source.status(),
                source.startDate(),
                source.endDate(),
                source.basis(),
                fromEquipmentId,
                actorId);
        recordChange(
                before.id(),
                before.startDate(),
                before.endDate(),
                source.startDate(),
                source.endDate(),
                INHERIT_REASON + ": 원래 장비의 보증을 이어받음",
                actorId);
    }

    @Override
    public void inheritWithDates(
            UUID fromEquipmentId,
            UUID toEquipmentId,
            LocalDate startDate,
            LocalDate endDate,
            String reason,
            UUID actorId) {
        String status = WarrantyRecord.statusOf(startDate, endDate);
        Optional<WarrantyRecord> current = findForUpdate(toEquipmentId);
        if (current.isPresent()) {
            WarrantyRecord before = current.get();
            replaceInherited(before.id(), status, startDate, endDate, "MANUAL", fromEquipmentId, actorId);
            recordChange(
                    before.id(),
                    before.startDate(),
                    before.endDate(),
                    startDate,
                    endDate,
                    INHERIT_REASON + ": " + reason,
                    actorId);
            return;
        }
        Source source = source(fromEquipmentId);
        UUID warrantyId = jdbc.sql("""
                        INSERT INTO equipment.warranties
                            (equipment_id, status, start_date, end_date, basis, inherited_from_equipment_id, created_by)
                        VALUES (:to, :status, :start, :end, 'MANUAL', :from, :actor)
                        RETURNING id
                        """)
                .param("to", toEquipmentId)
                .param("status", status)
                .param("start", startDate)
                .param("end", endDate)
                .param("from", fromEquipmentId)
                .param("actor", actorId)
                .query(UUID.class)
                .single();
        recordChange(warrantyId, source.startDate(), source.endDate(), startDate, endDate, reason, actorId);
    }

    @Override
    public void removeInherited(UUID fromEquipmentId, UUID toEquipmentId, UUID actorId) {
        // 새 장비에 원래 있던 보증을 승계로 바꿨으면 그 기록(INHERIT_REASON)의 이전 날짜로 되돌린다.
        Optional<Restore> restore = jdbc.sql("""
                        SELECT w.id, c.old_start_date, c.old_end_date
                        FROM equipment.warranties w
                        JOIN equipment.warranty_changes c ON c.warranty_id = w.id
                        WHERE w.equipment_id = :to AND w.inherited_from_equipment_id = :from
                          AND c.reason LIKE :marker
                        ORDER BY c.changed_at DESC, c.id DESC
                        LIMIT 1
                        FOR UPDATE OF w
                        """)
                .param("from", fromEquipmentId)
                .param("to", toEquipmentId)
                .param("marker", INHERIT_REASON + ":%")
                .query((rs, n) -> new Restore(
                        rs.getObject("id", UUID.class),
                        toLocalDate(rs.getDate("old_start_date")),
                        toLocalDate(rs.getDate("old_end_date"))))
                .optional();
        if (restore.isPresent()) {
            Restore r = restore.get();
            WarrantyRecord before = findForUpdate(toEquipmentId).orElseThrow();
            jdbc.sql("""
                            UPDATE equipment.warranties
                            SET status = :status, start_date = :start, end_date = :end,
                                inherited_from_equipment_id = NULL, updated_at = now(), updated_by = :actor,
                                version = version + 1
                            WHERE id = :id
                            """)
                    .param("id", r.warrantyId())
                    .param("status", WarrantyRecord.statusOf(r.startDate(), r.endDate()))
                    .param("start", r.startDate())
                    .param("end", r.endDate())
                    .param("actor", actorId)
                    .update();
            recordChange(
                    r.warrantyId(),
                    before.startDate(),
                    before.endDate(),
                    r.startDate(),
                    r.endDate(),
                    INHERIT_REASON + " 취소: 이전 보증으로 되돌림",
                    actorId);
            return;
        }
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

    /** 원래 장비의 보증. 기록이 없으면 미확인(#75). */
    private Source source(UUID equipmentId) {
        return jdbc.sql("""
                        SELECT status, start_date, end_date, basis FROM equipment.warranties
                        WHERE equipment_id = :id
                        """)
                .param("id", equipmentId)
                .query((rs, n) -> new Source(
                        rs.getString("status"),
                        toLocalDate(rs.getDate("start_date")),
                        toLocalDate(rs.getDate("end_date")),
                        rs.getString("basis")))
                .optional()
                .orElse(new Source("UNKNOWN", null, null, null));
    }

    private void replaceInherited(
            UUID warrantyId,
            String status,
            LocalDate startDate,
            LocalDate endDate,
            String basis,
            UUID fromEquipmentId,
            UUID actorId) {
        jdbc.sql("""
                        UPDATE equipment.warranties
                        SET status = :status, start_date = :start, end_date = :end, basis = :basis,
                            inherited_from_equipment_id = :from, updated_at = now(), updated_by = :actor,
                            version = version + 1
                        WHERE id = :id
                        """)
                .param("id", warrantyId)
                .param("status", status)
                .param("start", startDate)
                .param("end", endDate)
                .param("basis", basis)
                .param("from", fromEquipmentId)
                .param("actor", actorId)
                .update();
    }

    private record Source(String status, LocalDate startDate, LocalDate endDate, String basis) {}

    private record Restore(UUID warrantyId, LocalDate startDate, LocalDate endDate) {}

    @Override
    public void detachPassedOn(UUID equipmentId, UUID actorId) {
        Optional<WarrantyRecord> current = findForUpdate(equipmentId);
        if (current.isEmpty()) {
            UUID id = insert(equipmentId, "UNKNOWN", null, null, null, null, actorId);
            recordChange(id, null, null, null, null, REDELIVER_REASON, actorId);
            return;
        }
        WarrantyRecord before = current.get();
        boolean detached = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM equipment.warranty_changes WHERE warranty_id = :id AND reason = :reason)
                        """)
                .param("id", before.id())
                .param("reason", REDELIVER_REASON)
                .query(Boolean.class)
                .single();
        if (detached) {
            return;
        }
        update(before.id(), "UNKNOWN", null, null, null, before.note(), actorId);
        recordChange(before.id(), before.startDate(), before.endDate(), null, null, REDELIVER_REASON, actorId);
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
