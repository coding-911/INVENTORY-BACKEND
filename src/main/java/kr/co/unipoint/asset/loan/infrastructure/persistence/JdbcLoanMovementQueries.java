package kr.co.unipoint.asset.loan.infrastructure.persistence;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.loan.application.LoanMovementQueries;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link LoanMovementQueries}의 JdbcClient 구현. 장비는 {@code ix_ledger_entries_equipment_id}, 취소 여부는 {@code
 * ix_ledger_entries_reversal_of_entry_id}, 업체 소유 재고는 {@code stock_balances}의 재고 키 인덱스로 찾는다.
 */
@Component
class JdbcLoanMovementQueries implements LoanMovementQueries {

    /** 살아 있는 들어온 줄: 취소 줄이 아니고 취소되지 않음. */
    private static final String LIVE_ARRIVAL = """
            e.quantity_delta > 0 AND e.reversal_of_entry_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
            """;

    private final JdbcClient jdbc;

    JdbcLoanMovementQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> receivedEquipment(UUID loanId, Collection<UUID> equipmentIds) {
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT e.equipment_id
                        FROM inventory.ledger_entries e
                        JOIN loan.loan_lines l ON l.id = e.loan_line_id
                        WHERE l.loan_id = :loanId AND e.equipment_id IN (:ids) AND """ + " " + LIVE_ARRIVAL)
                .param("loanId", loanId)
                .param("ids", equipmentIds)
                .query(UUID.class)
                .list());
    }

    @Override
    public Set<UUID> returnOriginalEquipment(Collection<UUID> equipmentIds) {
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT e.equipment_id
                        FROM inventory.ledger_entries e
                        JOIN loan.loan_lines l ON l.id = e.loan_line_id
                        JOIN loan.loan_documents d ON d.id = l.loan_id
                        WHERE e.equipment_id IN (:ids)
                          AND d.direction = 'IN' AND d.status = 'OPEN' AND d.settlement_method = 'RETURN_ORIGINAL'
                          AND d.deleted_at IS NULL AND """ + " " + LIVE_ARRIVAL)
                .param("ids", equipmentIds)
                .query(UUID.class)
                .list());
    }

    @Override
    public Coverage returnOriginalCoverage(UUID partnerId, UUID productId) {
        return jdbc.sql("""
                        SELECT
                          (SELECT coalesce(sum(b.quantity), 0) FROM inventory.stock_balances b
                           WHERE b.product_id = :productId AND b.owner_type = 'THIRD_PARTY'
                             AND b.owner_partner_id = :partnerId) AS held,
                          (SELECT coalesce(sum(l.moved_quantity - l.settled_quantity), 0)
                           FROM loan.loan_documents d JOIN loan.loan_lines l ON l.loan_id = d.id
                           WHERE d.partner_id = :partnerId AND l.product_id = :productId
                             AND d.direction = 'IN' AND d.status = 'OPEN' AND d.settlement_method = 'RETURN_ORIGINAL'
                             AND d.deleted_at IS NULL AND l.deleted_at IS NULL) AS owed
                        """)
                .param("partnerId", partnerId)
                .param("productId", productId)
                .query((rs, n) -> new Coverage(rs.getInt("held"), rs.getInt("owed")))
                .single();
    }

    @Override
    public Coverage siteCoverage(UUID partnerId, UUID productId) {
        return jdbc.sql("""
                        SELECT
                          (SELECT coalesce(sum(b.quantity), 0) FROM inventory.stock_balances b
                           JOIN warehouse.locations loc ON loc.id = b.location_id
                           WHERE b.product_id = :productId AND b.owner_type = 'THIRD_PARTY'
                             AND b.owner_partner_id = :partnerId AND loc.location_type = 'CUSTOMER_SITE') AS held,
                          (SELECT coalesce(sum(l.moved_quantity - l.settled_quantity), 0)
                           FROM loan.loan_documents d JOIN loan.loan_lines l ON l.loan_id = d.id
                           WHERE d.partner_id = :partnerId AND l.product_id = :productId
                             AND d.direction = 'IN' AND d.status = 'OPEN' AND d.settlement_method = 'RETURN_ORIGINAL'
                             AND d.deleted_at IS NULL AND l.deleted_at IS NULL) AS owed
                        """)
                .param("partnerId", partnerId)
                .param("productId", productId)
                .query((rs, n) -> new Coverage(rs.getInt("held"), rs.getInt("owed")))
                .single();
    }

    @Override
    public Set<UUID> installedEquipment(UUID loanId) {
        return arrivedEquipment(
                loanId,
                "q.status = 'TEMP_INSTALLED' AND q.owner_type = 'THIRD_PARTY' AND q.owner_partner_id = d.partner_id");
    }

    @Override
    public Set<UUID> releasedEquipment(UUID loanId) {
        return arrivedEquipment(loanId, """
                (q.owner_type <> 'THIRD_PARTY' OR q.owner_partner_id IS DISTINCT FROM d.partner_id
                 OR q.status NOT IN ('IN_STOCK', 'INSPECTION', 'DEFECTIVE', 'IN_REPAIR', 'TEMP_INSTALLED'))""");
    }

    private Set<UUID> arrivedEquipment(UUID loanId, String condition) {
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT e.equipment_id
                        FROM inventory.ledger_entries e
                        JOIN loan.loan_lines l ON l.id = e.loan_line_id
                        JOIN loan.loan_documents d ON d.id = l.loan_id
                        JOIN equipment.equipment q ON q.id = e.equipment_id
                        WHERE l.loan_id = :loanId AND """ + " " + LIVE_ARRIVAL + " AND " + condition)
                .param("loanId", loanId)
                .query(UUID.class)
                .list());
    }

    @Override
    public boolean hasDirectDelivery(UUID loanId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                          SELECT 1 FROM delivery.delivery_lines dl
                          JOIN delivery.deliveries v ON v.id = dl.delivery_id
                          JOIN loan.loan_lines l ON l.id = dl.loan_line_id
                          WHERE l.loan_id = :loanId AND v.status = 'POSTED')
                        """).param("loanId", loanId).query(Boolean.class).single();
    }

    @Override
    public int activeRepayAllocations(UUID loanId) {
        return jdbc.sql("""
                        SELECT count(*) FROM allocation.allocations
                        WHERE loan_document_id = :loanId AND target_type = 'LOAN_REPAY' AND status = 'ACTIVE'
                        """).param("loanId", loanId).query(Integer.class).single();
    }

    @Override
    public Map<UUID, String> loanNos(Collection<UUID> loanIds) {
        Map<UUID, String> result = new HashMap<>();
        jdbc.sql("SELECT id, loan_no FROM loan.loan_documents WHERE id IN (:ids)")
                .param("ids", loanIds)
                .query((rs, n) -> result.put(rs.getObject("id", UUID.class), rs.getString("loan_no")))
                .list();
        return result;
    }
}
