package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.DraftLine;
import kr.co.unipoint.asset.inventory.domain.DraftLines;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link DraftLines}의 JdbcClient 구현. */
@Repository
class JdbcDraftLines implements DraftLines {

    private final JdbcClient jdbc;

    JdbcDraftLines(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UUID transactionId, List<DraftLine> lines) {
        for (DraftLine line : lines) {
            jdbc.sql("""
                            INSERT INTO inventory.draft_lines
                                (transaction_id, line_no, product_id, location_id, stock_condition, owner_type,
                                 owner_partner_id, quantity_delta, equipment_id)
                            VALUES (:t, :n, :p, :l, :c, :o, :op, :d, :e)
                            """)
                    .param("t", transactionId)
                    .param("n", line.lineNo())
                    .param("p", line.key().productId())
                    .param("l", line.key().locationId())
                    .param("c", line.key().condition().name())
                    .param("o", line.key().ownerType().name())
                    .param("op", line.key().ownerPartnerId())
                    .param("d", line.delta())
                    .param("e", line.equipmentId())
                    .update();
        }
    }

    @Override
    public List<DraftLine> find(UUID transactionId) {
        return jdbc.sql("""
                        SELECT line_no, product_id, location_id, stock_condition, owner_type, owner_partner_id,
                               quantity_delta, equipment_id
                        FROM inventory.draft_lines
                        WHERE transaction_id = :t
                        ORDER BY line_no
                        """)
                .param("t", transactionId)
                .query((rs, n) -> new DraftLine(
                        rs.getInt("line_no"),
                        StockKeyParams.read(rs),
                        rs.getInt("quantity_delta"),
                        rs.getObject("equipment_id", UUID.class)))
                .list();
    }
}
