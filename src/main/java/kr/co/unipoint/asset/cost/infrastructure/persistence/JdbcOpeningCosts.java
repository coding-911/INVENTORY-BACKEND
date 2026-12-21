package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.OpeningCost;
import kr.co.unipoint.asset.cost.domain.OpeningCostBasis;
import kr.co.unipoint.asset.cost.domain.OpeningCostKind;
import kr.co.unipoint.asset.cost.domain.OpeningCosts;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link OpeningCosts}의 JdbcClient 구현. 원장 행 id가 기본 키라 SQL로 넣고 고친다. */
@Repository
class JdbcOpeningCosts implements OpeningCosts {

    /** 단가를 넣을 수 있는 원장 행 (cost 조회와 같이 쓴다). {@code :transactionType}은 {@link OpeningCostKind#transactionType()}. */
    static final String COST_ENTRY = """
            t.transaction_type = :transactionType AND t.status = 'POSTED'
            AND e.owner_type = 'OWN' AND e.quantity_delta > 0
            AND e.reversal_of_entry_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
            """;

    private final JdbcClient jdbc;

    JdbcOpeningCosts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, LocalDate> lockEntries(OpeningCostKind kind, Collection<UUID> ledgerEntryIds) {
        Map<UUID, LocalDate> entries = new HashMap<>();
        if (ledgerEntryIds.isEmpty()) {
            return entries;
        }
        jdbc.sql("""
                        SELECT e.id, e.business_date
                        FROM inventory.ledger_entries e
                        JOIN inventory.stock_transactions t ON t.id = e.transaction_id
                        WHERE e.id IN (:ids) AND
                        """ + COST_ENTRY + """
                        ORDER BY t.id
                        FOR SHARE OF t
                        """)
                .param("ids", ledgerEntryIds)
                .param("transactionType", kind.transactionType())
                .query((rs, n) ->
                        entries.put(rs.getObject("id", UUID.class), rs.getObject("business_date", LocalDate.class)))
                .list();
        return entries;
    }

    @Override
    public Map<UUID, OpeningCost> lockAll(Collection<UUID> ledgerEntryIds) {
        Map<UUID, OpeningCost> costs = new HashMap<>();
        if (ledgerEntryIds.isEmpty()) {
            return costs;
        }
        jdbc.sql("""
                        SELECT * FROM cost.opening_costs
                        WHERE ledger_entry_id IN (:ids)
                        ORDER BY ledger_entry_id
                        FOR UPDATE
                        """)
                .param("ids", ledgerEntryIds)
                .query(JdbcOpeningCosts::cost)
                .list()
                .forEach(cost -> costs.put(cost.ledgerEntryId(), cost));
        return costs;
    }

    @Override
    public void insert(OpeningCost cost, UUID actorId) {
        jdbc.sql("""
                        INSERT INTO cost.opening_costs
                            (ledger_entry_id, unit_cost, currency, exchange_rate, exchange_rate_date, unit_cost_krw,
                             note, attribution_basis, attribution_date, created_by)
                        VALUES (:id, :cost, :currency, :rate, :rateDate, :krw, :note, :basis, :attributionDate, :actor)
                        """).params(values(cost)).param("actor", actorId).update();
    }

    @Override
    public boolean update(OpeningCost cost, UUID actorId) {
        return jdbc.sql("""
                        UPDATE cost.opening_costs
                        SET unit_cost = :cost, currency = :currency, exchange_rate = :rate,
                            exchange_rate_date = :rateDate, unit_cost_krw = :krw, note = :note,
                            attribution_basis = :basis, attribution_date = :attributionDate,
                            updated_at = now(), updated_by = :actor, version = version + 1
                        WHERE ledger_entry_id = :id AND version = :version
                        """)
                        .params(values(cost))
                        .param("actor", actorId)
                        .param("version", cost.version())
                        .update()
                == 1;
    }

    @Override
    public void delete(UUID ledgerEntryId) {
        jdbc.sql("DELETE FROM cost.opening_costs WHERE ledger_entry_id = :id")
                .param("id", ledgerEntryId)
                .update();
    }

    private static Map<String, Object> values(OpeningCost cost) {
        PriceTerms terms = cost.terms();
        Map<String, Object> values = new HashMap<>();
        values.put("id", cost.ledgerEntryId());
        values.put("cost", terms.amount());
        values.put("currency", terms.currency());
        values.put("rate", terms.exchangeRate());
        values.put("rateDate", terms.exchangeRateDate());
        values.put("krw", terms.krw());
        values.put("note", cost.note());
        values.put("basis", cost.basis().name());
        values.put("attributionDate", cost.attributionDate());
        return values;
    }

    private static OpeningCost cost(ResultSet rs, int rowNum) throws SQLException {
        return new OpeningCost(
                rs.getObject("ledger_entry_id", UUID.class),
                new PriceTerms(
                        rs.getObject("unit_cost", BigDecimal.class),
                        rs.getString("currency").trim(),
                        rs.getObject("exchange_rate", BigDecimal.class),
                        rs.getObject("exchange_rate_date", LocalDate.class)),
                rs.getString("note"),
                OpeningCostBasis.valueOf(rs.getString("attribution_basis")),
                rs.getObject("attribution_date", LocalDate.class),
                rs.getInt("version"));
    }
}
