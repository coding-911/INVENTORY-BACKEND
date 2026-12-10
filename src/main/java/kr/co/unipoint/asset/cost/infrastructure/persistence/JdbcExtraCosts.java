package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.ExtraCost;
import kr.co.unipoint.asset.cost.domain.ExtraCostBasis;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;
import kr.co.unipoint.asset.cost.domain.ExtraCosts;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link ExtraCosts}의 JdbcClient 구현. 대차 문서는 loan 테이블을 잠가 읽기만 한다(directory-structure 5절). */
@Repository
class JdbcExtraCosts implements ExtraCosts {

    private final JdbcClient jdbc;

    JdbcExtraCosts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ExtraCost> lock(UUID id) {
        return jdbc.sql("SELECT * FROM cost.extra_costs WHERE id = :id AND deleted_at IS NULL FOR UPDATE")
                .param("id", id)
                .query(JdbcExtraCosts::cost)
                .optional();
    }

    @Override
    public UUID insert(ExtraCost cost, UUID actorId) {
        return jdbc.sql("""
                        INSERT INTO cost.extra_costs
                            (project_id, cost_type, amount, currency, exchange_rate, exchange_rate_date, amount_krw,
                             cost_date, trade_document_id, loan_document_id, note, attribution_basis, attribution_date,
                             created_by)
                        VALUES (:project, :type, :amount, :currency, :rate, :rateDate, :krw, :costDate, :trade, :loan,
                                :note, :basis, :attributionDate, :actor)
                        RETURNING id
                        """)
                .params(values(cost))
                .param("actor", actorId)
                .query(UUID.class)
                .single();
    }

    @Override
    public boolean update(ExtraCost cost, UUID actorId) {
        return jdbc.sql("""
                        UPDATE cost.extra_costs
                        SET cost_type = :type, amount = :amount, currency = :currency, exchange_rate = :rate,
                            exchange_rate_date = :rateDate, amount_krw = :krw, cost_date = :costDate,
                            trade_document_id = :trade, loan_document_id = :loan, note = :note,
                            attribution_basis = :basis, attribution_date = :attributionDate,
                            updated_at = now(), updated_by = :actor, version = version + 1
                        WHERE id = :id AND version = :version AND deleted_at IS NULL
                        """)
                        .params(values(cost))
                        .param("id", cost.id())
                        .param("actor", actorId)
                        .param("version", cost.version())
                        .update()
                == 1;
    }

    @Override
    public boolean delete(UUID id, int version, UUID actorId) {
        return jdbc.sql("""
                        UPDATE cost.extra_costs
                        SET deleted_at = now(), deleted_by = :actor, version = version + 1
                        WHERE id = :id AND version = :version AND deleted_at IS NULL
                        """)
                        .param("id", id)
                        .param("version", version)
                        .param("actor", actorId)
                        .update()
                == 1;
    }

    @Override
    public Optional<String> lockLoanDirection(UUID loanDocumentId) {
        return jdbc.sql("SELECT direction FROM loan.loan_documents WHERE id = :id AND deleted_at IS NULL FOR SHARE")
                .param("id", loanDocumentId)
                .query(String.class)
                .optional();
    }

    private static Map<String, Object> values(ExtraCost cost) {
        PriceTerms terms = cost.terms();
        Map<String, Object> values = new HashMap<>();
        values.put("project", cost.projectId());
        values.put("type", cost.costType().name());
        values.put("amount", terms.amount());
        values.put("currency", terms.currency());
        values.put("rate", terms.exchangeRate());
        values.put("rateDate", terms.exchangeRateDate());
        values.put("krw", cost.amountKrw());
        values.put("costDate", cost.costDate());
        values.put("trade", cost.tradeDocumentId());
        values.put("loan", cost.loanDocumentId());
        values.put("note", cost.note());
        values.put("basis", cost.basis().name());
        values.put("attributionDate", cost.attributionDate());
        return values;
    }

    private static ExtraCost cost(ResultSet rs, int rowNum) throws SQLException {
        return new ExtraCost(
                rs.getObject("id", UUID.class),
                rs.getObject("project_id", UUID.class),
                ExtraCostType.valueOf(rs.getString("cost_type")),
                new PriceTerms(
                        rs.getObject("amount", BigDecimal.class),
                        rs.getString("currency").trim(),
                        rs.getObject("exchange_rate", BigDecimal.class),
                        rs.getObject("exchange_rate_date", LocalDate.class)),
                rs.getObject("cost_date", LocalDate.class),
                rs.getObject("trade_document_id", UUID.class),
                rs.getObject("loan_document_id", UUID.class),
                rs.getString("note"),
                ExtraCostBasis.valueOf(rs.getString("attribution_basis")),
                rs.getObject("attribution_date", LocalDate.class),
                rs.getInt("version"));
    }
}
