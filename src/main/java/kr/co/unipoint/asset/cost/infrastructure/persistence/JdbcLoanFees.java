package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LoanFee;
import kr.co.unipoint.asset.cost.domain.LoanFeeBasis;
import kr.co.unipoint.asset.cost.domain.LoanFees;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link LoanFees}의 JdbcClient 구현. 대차 문서·정산은 loan 테이블을 잠가 읽기만 한다(directory-structure 5절). */
@Repository
class JdbcLoanFees implements LoanFees {

    /** 대여료 귀속의 마지막 정산일: 반영된 정산 중 가장 늦은 날. */
    static final String LAST_SETTLED = """
            (SELECT max(s.settled_date) FROM loan.loan_settlements s JOIN loan.loan_lines l ON l.id = s.loan_line_id
             WHERE l.loan_id = d.id AND s.status = 'POSTED')
            """;

    private final JdbcClient jdbc;

    JdbcLoanFees(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<FeeLoan> lockLoan(UUID loanDocumentId) {
        return jdbc.sql("SELECT d.id, d.direction, d.status, d.due_date, " + LAST_SETTLED + """
                         AS last_settled
                        FROM loan.loan_documents d
                        WHERE d.id = :id AND d.deleted_at IS NULL
                        FOR SHARE OF d
                        """)
                .param("id", loanDocumentId)
                .query((rs, n) -> new FeeLoan(
                        rs.getObject("id", UUID.class),
                        rs.getString("direction"),
                        rs.getString("status"),
                        rs.getObject("due_date", LocalDate.class),
                        rs.getObject("last_settled", LocalDate.class)))
                .optional();
    }

    @Override
    public Optional<LoanFee> lock(UUID loanDocumentId) {
        return jdbc.sql("SELECT * FROM cost.loan_fees WHERE loan_document_id = :id FOR UPDATE")
                .param("id", loanDocumentId)
                .query(JdbcLoanFees::fee)
                .optional();
    }

    @Override
    public void insert(LoanFee fee, UUID actorId) {
        jdbc.sql("""
                        INSERT INTO cost.loan_fees
                            (loan_document_id, amount, currency, exchange_rate, exchange_rate_date, amount_krw,
                             attribution_basis, attribution_date, created_by)
                        VALUES (:id, :amount, :currency, :rate, :rateDate, :krw, :basis, :attributionDate, :actor)
                        """).params(values(fee)).param("actor", actorId).update();
    }

    @Override
    public boolean update(LoanFee fee, UUID actorId) {
        return jdbc.sql("""
                        UPDATE cost.loan_fees
                        SET amount = :amount, currency = :currency, exchange_rate = :rate,
                            exchange_rate_date = :rateDate, amount_krw = :krw, attribution_basis = :basis,
                            attribution_date = :attributionDate, updated_at = now(), updated_by = :actor,
                            version = version + 1
                        WHERE loan_document_id = :id AND version = :version
                        """)
                        .params(values(fee))
                        .param("actor", actorId)
                        .param("version", fee.version())
                        .update()
                == 1;
    }

    @Override
    public void delete(UUID loanDocumentId) {
        jdbc.sql("DELETE FROM cost.loan_fees WHERE loan_document_id = :id")
                .param("id", loanDocumentId)
                .update();
    }

    private static Map<String, Object> values(LoanFee fee) {
        PriceTerms terms = fee.terms();
        Map<String, Object> values = new HashMap<>();
        values.put("id", fee.loanDocumentId());
        values.put("amount", terms.amount());
        values.put("currency", terms.currency());
        values.put("rate", terms.exchangeRate());
        values.put("rateDate", terms.exchangeRateDate());
        values.put("krw", fee.amountKrw());
        values.put("basis", fee.basis().name());
        values.put("attributionDate", fee.attributionDate());
        return values;
    }

    static LoanFee fee(ResultSet rs, int rowNum) throws SQLException {
        return new LoanFee(
                rs.getObject("loan_document_id", UUID.class),
                new PriceTerms(
                        rs.getObject("amount", BigDecimal.class),
                        rs.getString("currency").trim(),
                        rs.getObject("exchange_rate", BigDecimal.class),
                        rs.getObject("exchange_rate_date", LocalDate.class)),
                LoanFeeBasis.valueOf(rs.getString("attribution_basis")),
                rs.getObject("attribution_date", LocalDate.class),
                rs.getInt("version"));
    }
}
