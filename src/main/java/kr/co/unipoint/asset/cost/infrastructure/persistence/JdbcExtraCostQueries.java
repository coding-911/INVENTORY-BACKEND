package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.ExtraCostFilter;
import kr.co.unipoint.asset.cost.application.ExtraCostQueries;
import kr.co.unipoint.asset.cost.application.ExtraCostView;
import kr.co.unipoint.asset.cost.application.ExtraCostView.LoanDocumentRef;
import kr.co.unipoint.asset.cost.application.ExtraCostView.ProjectRef;
import kr.co.unipoint.asset.cost.application.ExtraCostView.TradeDocumentRef;
import kr.co.unipoint.asset.cost.domain.ExtraCostBasis;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link ExtraCostQueries}의 JdbcClient 구현. 프로젝트·거래 문서·대차 문서는 아래 모듈 테이블을 읽는다(조회 JOIN). */
@Repository
class JdbcExtraCostQueries implements ExtraCostQueries {

    private static final String FROM = """
            FROM cost.extra_costs c
            JOIN project.projects p ON p.id = c.project_id
            LEFT JOIN project.trade_documents d ON d.id = c.trade_document_id
            LEFT JOIN loan.loan_documents l ON l.id = c.loan_document_id
            WHERE c.deleted_at IS NULL
            """;

    private static final String SELECT = """
            SELECT c.*, p.project_code, p.project_name, d.document_no, d.trade_type, l.loan_no, l.direction
            """;

    private static final String ORDER = " ORDER BY c.cost_date DESC, c.created_at DESC, c.id DESC";

    private final JdbcClient jdbc;

    JdbcExtraCostQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ExtraCostPage findPage(ExtraCostFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.projectId() != null) {
            conditions.add("c.project_id = :project");
            params.put("project", filter.projectId());
        }
        if (filter.costType() != null) {
            conditions.add("c.cost_type = :type");
            params.put("type", filter.costType().name());
        }
        if (filter.loanDocumentId() != null) {
            conditions.add("c.loan_document_id = :loan");
            params.put("loan", filter.loanDocumentId());
        }
        if (filter.tradeDocumentId() != null) {
            conditions.add("c.trade_document_id = :trade");
            params.put("trade", filter.tradeDocumentId());
        }
        if (filter.costDateFrom() != null) {
            conditions.add("c.cost_date >= :from");
            params.put("from", filter.costDateFrom());
        }
        if (filter.costDateTo() != null) {
            conditions.add("c.cost_date <= :to");
            params.put("to", filter.costDateTo());
        }
        String where = FROM + conditions.stream().map(c -> " AND " + c).reduce("", String::concat);
        record Total(long count, BigDecimal krw) {}
        Total total = jdbc.sql("SELECT count(*) AS count, coalesce(sum(c.amount_krw), 0) AS krw " + where)
                .params(params)
                .query((rs, n) -> new Total(rs.getLong("count"), rs.getBigDecimal("krw")))
                .single();
        if (total.count() == 0) {
            return new ExtraCostPage(new PageImpl<>(List.of(), pageable, 0), total.krw());
        }
        ClosedPeriods closed = ClosedPeriods.read(jdbc);
        List<ExtraCostView> items = jdbc.sql(SELECT + where + ORDER + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, n) -> view(rs, closed))
                .list();
        return new ExtraCostPage(new PageImpl<>(items, pageable, total.count()), total.krw());
    }

    @Override
    public Optional<ExtraCostView> findById(UUID id) {
        ClosedPeriods closed = ClosedPeriods.read(jdbc);
        return jdbc.sql(SELECT + FROM + " AND c.id = :id")
                .param("id", id)
                .query((rs, n) -> view(rs, closed))
                .optional();
    }

    private static ExtraCostView view(ResultSet rs, ClosedPeriods closed) throws SQLException {
        UUID documentId = rs.getObject("trade_document_id", UUID.class);
        UUID loanId = rs.getObject("loan_document_id", UUID.class);
        ExtraCostBasis basis = ExtraCostBasis.valueOf(rs.getString("attribution_basis"));
        LocalDate costDate = rs.getObject("cost_date", LocalDate.class);
        LocalDate attributionDate = rs.getObject("attribution_date", LocalDate.class);
        String period = ClosedPeriods.period(basis == ExtraCostBasis.MANUAL ? attributionDate : costDate);
        return new ExtraCostView(
                rs.getObject("id", UUID.class),
                new ProjectRef(
                        rs.getObject("project_id", UUID.class),
                        rs.getString("project_code"),
                        rs.getString("project_name")),
                ExtraCostType.valueOf(rs.getString("cost_type")),
                rs.getBigDecimal("amount"),
                rs.getString("currency").trim(),
                rs.getBigDecimal("exchange_rate"),
                rs.getObject("exchange_rate_date", LocalDate.class),
                rs.getBigDecimal("amount_krw"),
                costDate,
                documentId == null
                        ? null
                        : new TradeDocumentRef(documentId, rs.getString("document_no"), rs.getString("trade_type")),
                loanId == null ? null : new LoanDocumentRef(loanId, rs.getString("loan_no"), rs.getString("direction")),
                rs.getString("note"),
                basis,
                attributionDate,
                period,
                closed.contains(period),
                rs.getInt("version"));
    }
}
