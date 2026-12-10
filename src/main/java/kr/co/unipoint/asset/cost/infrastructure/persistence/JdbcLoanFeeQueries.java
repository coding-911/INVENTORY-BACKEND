package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.LoanFeeQueries;
import kr.co.unipoint.asset.cost.application.LoanFeeView;
import kr.co.unipoint.asset.cost.domain.LoanFee;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link LoanFeeQueries}의 JdbcClient 구현. 대차 문서·정산은 loan 테이블을 읽는다(조회 JOIN). */
@Repository
class JdbcLoanFeeQueries implements LoanFeeQueries {

    private final JdbcClient jdbc;

    JdbcLoanFeeQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LoanFeeLookup> find(UUID loanDocumentId) {
        ClosedPeriods closed = ClosedPeriods.read(jdbc);
        return jdbc.sql("SELECT d.id AS loan_id, d.direction, d.due_date, " + JdbcLoanFees.LAST_SETTLED + """
                         AS last_settled, f.*
                        FROM loan.loan_documents d
                        LEFT JOIN cost.loan_fees f ON f.loan_document_id = d.id
                        WHERE d.id = :id AND d.deleted_at IS NULL
                        """)
                .param("id", loanDocumentId)
                .query((rs, n) -> {
                    UUID loanId = rs.getObject("loan_id", UUID.class);
                    if (rs.getObject("loan_document_id", UUID.class) == null) {
                        return new LoanFeeLookup(
                                rs.getString("direction"),
                                new LoanFeeView(loanId, null, null, null, null, null, null, null, null, false, null));
                    }
                    LoanFee fee = JdbcLoanFees.fee(rs, n);
                    LocalDate attributed = switch (fee.basis()) {
                        case MANUAL -> fee.attributionDate();
                        case DUE_DATE -> rs.getObject("due_date", LocalDate.class);
                        case SETTLED_DATE -> rs.getObject("last_settled", LocalDate.class);
                    };
                    String period = ClosedPeriods.period(attributed);
                    return new LoanFeeLookup(
                            rs.getString("direction"),
                            new LoanFeeView(
                                    loanId,
                                    fee.terms().amount(),
                                    fee.terms().currency(),
                                    fee.terms().exchangeRate(),
                                    fee.terms().exchangeRateDate(),
                                    rs.getBigDecimal("amount_krw"),
                                    fee.basis(),
                                    fee.attributionDate(),
                                    period,
                                    closed.contains(period),
                                    fee.version()));
                })
                .optional();
    }
}
